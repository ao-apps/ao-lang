/*
 * ao-lang - Minimal Java library with no external dependencies shared by many other projects.
 * Copyright (C) 2026  AO Industries, Inc.
 *     support@aoindustries.com
 *     7262 Bull Pen Cir
 *     Mobile, AL 36695
 *
 * This file is part of ao-lang.
 *
 * ao-lang is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * ao-lang is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with ao-lang.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.aoapps.lang.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

import com.aoapps.lang.exception.WrappedException;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

public class BufferManagerTest {

  private static byte[] getDirtyBytes(byte fillValue) {
    byte[] buff = BufferManager.Bytes.get();
    Arrays.fill(buff, fillValue);
    BufferManager.Bytes.release(buff, 0);
    return buff;
  }

  private static char[] getDirtyChars(char fillValue) {
    char[] buff = BufferManager.Chars.get();
    Arrays.fill(buff, fillValue);
    BufferManager.Chars.release(buff, 0);
    return buff;
  }

  //
  // Temporal Cache Locality (LIFO)
  //

  @Test
  public void testBytesLifoReuse() {
    byte[] first = BufferManager.Bytes.get();
    byte[] second = BufferManager.Bytes.get();
    BufferManager.Bytes.release(first, 0);
    BufferManager.Bytes.release(second, 0);

    // Most recently released buffer should be returned first
    byte[] popped1 = BufferManager.Bytes.get();
    byte[] popped2 = BufferManager.Bytes.get();
    try {
      assertSame(second, popped1);
      assertSame(first, popped2);
    } finally {
      BufferManager.Bytes.release(popped2, 0);
      BufferManager.Bytes.release(popped1, 0);
    }
  }

  @Test
  public void testCharsLifoReuse() {
    char[] first = BufferManager.Chars.get();
    char[] second = BufferManager.Chars.get();
    BufferManager.Chars.release(first, 0);
    BufferManager.Chars.release(second, 0);

    char[] popped1 = BufferManager.Chars.get();
    char[] popped2 = BufferManager.Chars.get();
    try {
      assertSame(second, popped1);
      assertSame(first, popped2);
    } finally {
      BufferManager.Chars.release(popped2, 0);
      BufferManager.Chars.release(popped1, 0);
    }
  }

  //
  // ZeroFill Behavior (Bytes)
  //

  @Test
  public void testBytesMarkPartialAndHighWaterMark() {
    byte[] expectedBuff = getDirtyBytes((byte) 0x5A);

    String result = BufferManager.Bytes.call((buff, zeroFill) -> {
      assertSame(expectedBuff, buff);
      assertEquals(10, zeroFill.mark(10));
      assertEquals(25, zeroFill.mark(25));
      // Lower mark should not reduce high-water mark
      assertEquals(5, zeroFill.mark(5));
      // Negative mark (e.g., EOF) should not reduce high-water mark
      assertEquals(-1, zeroFill.mark(-1));
      return "ok";
    });

    assertEquals("ok", result);

    byte[] after = BufferManager.Bytes.get();
    try {
      assertSame(expectedBuff, after);
      for (int i = 0; i < 25; i++) {
        assertEquals("Index " + i + " should be zeroed", 0, after[i]);
      }
      for (int i = 25; i < BufferManager.BUFFER_SIZE; i++) {
        assertEquals("Index " + i + " should remain untouched", (byte) 0x5A, after[i]);
      }
    } finally {
      BufferManager.Bytes.release(after, BufferManager.BUFFER_SIZE);
    }
  }

  @Test
  public void testBytesImmediateEofZeroesNothing() {
    byte[] expectedBuff = getDirtyBytes((byte) 0x7F);

    BufferManager.Bytes.run((buff, zeroFill) -> {
      assertSame(expectedBuff, buff);
      assertEquals(-1, zeroFill.mark(-1));
    });

    byte[] after = BufferManager.Bytes.get();
    try {
      assertSame(expectedBuff, after);
      for (int i = 0; i < BufferManager.BUFFER_SIZE; i++) {
        assertEquals((byte) 0x7F, after[i]);
      }
    } finally {
      BufferManager.Bytes.release(after, BufferManager.BUFFER_SIZE);
    }
  }

  @Test
  public void testBytesNeverMarkedFallsBackToFullZeroFill() {
    byte[] expectedBuff = getDirtyBytes((byte) 0x33);

    BufferManager.Bytes.run((buff, zeroFill) -> {
      assertSame(expectedBuff, buff);
      // Intentionally do not call zeroFill
    });

    byte[] after = BufferManager.Bytes.get();
    try {
      assertSame(expectedBuff, after);
      for (int i = 0; i < BufferManager.BUFFER_SIZE; i++) {
        assertEquals(0, after[i]);
      }
    } finally {
      BufferManager.Bytes.release(after, 0);
    }
  }

  @Test
  public void testBytesNoneAndSubsequentMark() {
    byte[] expectedBuff = getDirtyBytes((byte) 0x44);

    // none() overrides previous mark(100)
    BufferManager.Bytes.run((buff, zeroFill) -> {
      zeroFill.mark(100);
      zeroFill.none();
    });

    byte[] afterNone = BufferManager.Bytes.get();
    try {
      assertSame(expectedBuff, afterNone);
      for (int i = 0; i < BufferManager.BUFFER_SIZE; i++) {
        assertEquals((byte) 0x44, afterNone[i]);
      }
    } finally {
      BufferManager.Bytes.release(afterNone, 0);
    }

    // mark(12) after none() restores zero-filling up to 12
    BufferManager.Bytes.run((buff, zeroFill) -> {
      zeroFill.mark(100);
      zeroFill.none();
      zeroFill.mark(12);
    });

    byte[] afterRemark = BufferManager.Bytes.get();
    try {
      assertSame(expectedBuff, afterRemark);
      for (int i = 0; i < 12; i++) {
        assertEquals(0, afterRemark[i]);
      }
      for (int i = 12; i < BufferManager.BUFFER_SIZE; i++) {
        assertEquals((byte) 0x44, afterRemark[i]);
      }
    } finally {
      BufferManager.Bytes.release(afterRemark, BufferManager.BUFFER_SIZE);
    }
  }

  @Test
  public void testBytesAllOverridesPreviousNone() {
    byte[] expectedBuff = getDirtyBytes((byte) 0x22);

    BufferManager.Bytes.run((buff, zeroFill) -> {
      zeroFill.none();
      zeroFill.all();
    });

    byte[] after = BufferManager.Bytes.get();
    try {
      assertSame(expectedBuff, after);
      for (int i = 0; i < BufferManager.BUFFER_SIZE; i++) {
        assertEquals(0, after[i]);
      }
    } finally {
      BufferManager.Bytes.release(after, 0);
    }
  }

  //
  // ZeroFill Behavior (Chars)
  //

  @Test
  public void testCharsMarkPartialAndHighWaterMark() {
    char[] expectedBuff = getDirtyChars('X');

    int result = BufferManager.Chars.call((buff, zeroFill) -> {
      assertSame(expectedBuff, buff);
      assertEquals(8, zeroFill.mark(8));
      assertEquals(20, zeroFill.mark(20));
      assertEquals(3, zeroFill.mark(3));
      assertEquals(-1, zeroFill.mark(-1));
      return 42;
    });

    assertEquals(42, result);

    char[] after = BufferManager.Chars.get();
    try {
      assertSame(expectedBuff, after);
      for (int i = 0; i < 20; i++) {
        assertEquals(0, after[i]);
      }
      for (int i = 20; i < BufferManager.BUFFER_SIZE; i++) {
        assertEquals('X', after[i]);
      }
    } finally {
      BufferManager.Chars.release(after, BufferManager.BUFFER_SIZE);
    }
  }

  @Test
  public void testCharsNeverMarkedFallsBackToFullZeroFill() {
    char[] expectedBuff = getDirtyChars('Z');

    BufferManager.Chars.run((buff, zeroFill) -> {
      assertSame(expectedBuff, buff);
    });

    char[] after = BufferManager.Chars.get();
    try {
      assertSame(expectedBuff, after);
      for (int i = 0; i < BufferManager.BUFFER_SIZE; i++) {
        assertEquals(0, after[i]);
      }
    } finally {
      BufferManager.Chars.release(after, 0);
    }
  }

  //
  // Bounds Validation & Exception Handling
  //

  @Test
  public void testMarkExceedsBufferSizeThrowsAndFullZeroes() {
    byte[] expectedBuff = getDirtyBytes((byte) 0x66);

    try {
      BufferManager.Bytes.run((buff, zeroFill) -> {
        zeroFill.none();
        zeroFill.mark(BufferManager.BUFFER_SIZE + 1);
      });
      fail("Expected IllegalArgumentException");
    } catch (IllegalArgumentException expected) {
      // Expected
    }

    byte[] after = BufferManager.Bytes.get();
    try {
      assertSame(expectedBuff, after);
      for (int i = 0; i < BufferManager.BUFFER_SIZE; i++) {
        assertEquals("Buffer must be fully zeroed on exception", 0, after[i]);
      }
    } finally {
      BufferManager.Bytes.release(after, 0);
    }
  }

  @Test
  public void testCheckedExceptionThrownDirectlyAndFullZeroes() {
    char[] expectedBuff = getDirtyChars('Q');
    IOException simulated = new IOException("simulated failure");

    try {
      BufferManager.Chars.call(IOException.class, IOException::new, (buff, zeroFill) -> {
        zeroFill.none();
        throw simulated;
      });
      fail("Expected IOException");
    } catch (IOException e) {
      assertSame(simulated, e);
    }

    char[] after = BufferManager.Chars.get();
    try {
      assertSame(expectedBuff, after);
      for (int i = 0; i < BufferManager.BUFFER_SIZE; i++) {
        assertEquals("Buffer must be fully zeroed on checked exception", 0, after[i]);
      }
    } finally {
      BufferManager.Chars.release(after, 0);
    }
  }

  @Test
  public void testBytesCheckedExceptionWrappedIntoDeclaredExceptionType() {
    byte[] expectedBuff = getDirtyBytes((byte) 0x11);
    Exception checkedCause = new Exception("checked cause");
    AtomicReference<byte[]> seenRef = new AtomicReference<>();

    try {
      BufferManager.Bytes.<Void, Exception>call(IOException.class, IOException::new, (buff, zeroFill) -> {
        seenRef.set(buff);
        zeroFill.none();
        throw checkedCause;
      });
      fail("Expected IOException");
    } catch (IOException e) {
      assertSame(checkedCause, e.getCause());
    } catch (Exception e) {
      fail("Expected Exception to be wrapped in IOException, got: " + e);
    }

    byte[] after = BufferManager.Bytes.get();
    try {
      assertSame(expectedBuff, after);
      assertSame(expectedBuff, seenRef.get());
      for (int i = 0; i < BufferManager.BUFFER_SIZE; i++) {
        assertEquals(0, after[i]);
      }
    } finally {
      BufferManager.Bytes.release(after, 0);
    }
  }

  @Test
  public void testCharsCheckedExceptionWrappedIntoDeclaredExceptionType() {
    char[] expectedBuff = getDirtyChars('W');
    Exception checkedCause = new Exception("checked cause");
    AtomicReference<char[]> seenRef = new AtomicReference<>();

    try {
      BufferManager.Chars.<Void, Exception>call(IOException.class, IOException::new, (buff, zeroFill) -> {
        seenRef.set(buff);
        zeroFill.none();
        throw checkedCause;
      });
      fail("Expected IOException");
    } catch (IOException e) {
      assertSame(checkedCause, e.getCause());
    } catch (Exception e) {
      fail("Expected Exception to be wrapped in IOException, got: " + e);
    }

    char[] after = BufferManager.Chars.get();
    try {
      assertSame(expectedBuff, after);
      assertSame(expectedBuff, seenRef.get());
      for (int i = 0; i < BufferManager.BUFFER_SIZE; i++) {
        assertEquals(0, after[i]);
      }
    } finally {
      BufferManager.Chars.release(after, 0);
    }
  }

  @Test
  public void testBytesUncheckedOverloadPropagatesRuntimeExceptionAndFullZeroes() {
    byte[] expectedBuff = getDirtyBytes((byte) 0x11);
    IllegalStateException uncheckedCause = new IllegalStateException("unchecked cause");

    try {
      BufferManager.Bytes.call((buff, zeroFill) -> {
        zeroFill.none();
        throw uncheckedCause;
      });
      fail("Expected IllegalStateException");
    } catch (IllegalStateException e) {
      assertSame(uncheckedCause, e);
    }

    byte[] after = BufferManager.Bytes.get();
    try {
      assertSame(expectedBuff, after);
      for (int i = 0; i < BufferManager.BUFFER_SIZE; i++) {
        assertEquals(0, after[i]);
      }
    } finally {
      BufferManager.Bytes.release(after, 0);
    }
  }

  @Test
  public void testCharsUncheckedOverloadPropagatesRuntimeExceptionAndFullZeroes() {
    char[] expectedBuff = getDirtyChars('W');
    IllegalStateException uncheckedCause = new IllegalStateException("unchecked cause");

    try {
      BufferManager.Chars.call((buff, zeroFill) -> {
        zeroFill.none();
        throw uncheckedCause;
      });
      fail("Expected IllegalStateException");
    } catch (IllegalStateException e) {
      assertSame(uncheckedCause, e);
    }

    char[] after = BufferManager.Chars.get();
    try {
      assertSame(expectedBuff, after);
      for (int i = 0; i < BufferManager.BUFFER_SIZE; i++) {
        assertEquals(0, after[i]);
      }
    } finally {
      BufferManager.Chars.release(after, 0);
    }
  }
}
