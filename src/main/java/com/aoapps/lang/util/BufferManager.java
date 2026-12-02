/*
 * ao-lang - Minimal Java library with no external dependencies shared by many other projects.
 * Copyright (C) 2000, 2001, 2002, 2003, 2004, 2005, 2006, 2007, 2008, 2009, 2010, 2011, 2013, 2016, 2017, 2018, 2019, 2020, 2021, 2022, 2024, 2026  AO Industries, Inc.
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

import java.lang.ref.SoftReference;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.concurrent.atomic.AtomicLong;

/**
 * {@link BufferManager} manages a reusable pool of {@code byte[]} and {@code char[]} buffers.
 * This avoids the repetitive allocation of memory for an operation that only needs a temporary buffer.
 * The buffers are stored as {@link ThreadLocal} to maximize cache locality.
 *
 * <p>Do not use if intra-thread security is more important than performance.</p>
 *
 * <p>The buffers are not necessarily cleared between invocations so the results of previous operations may be available
 * to additional callers.  On the scale of security versus performance, this is biased toward performance.
 * However, being thread local there remains some control over the visibility of the data.</p>
 *
 * <p>Buffers should not be passed between threads.
 * Giving a thread a buffer you didn't get from it could result in a memory or information leak.
 * Soft references are used to avoid full-on memory leaks, but keeping buffers to a single thread
 * is optimal.</p>
 *
 * <p>Under no circumstances should a buffer be released more than once.  This may result
 * in the buffer being allocated twice at the same time, with resulting data corruption.</p>
 *
 * <p>The Java virtual machine has improved greatly over the years.  However, we still believe
 * this buffer management to be valuable to reduce garbage collection pressure.  If this ever
 * proves to not be the case, the implementation here can be simply changed to create new
 * arrays on each use.</p>
 *
 * @author  AO Industries, Inc.
 */
public final class BufferManager {

  /** Make no instances. */
  private BufferManager() {
    throw new AssertionError();
  }

  /**
   * The size of buffers that are returned.
   *
   * <p>Note: This value should probably never be changed due to being
   * built into many projects as a compile-time constant.</p>
   */
  public static final int BUFFER_SIZE = 4096;

  static {
    assert BUFFER_SIZE <= Short.MAX_VALUE : "BUFFER_SIZE must be <= Short.MAX_VALUE to not break wire protocols.";
  }

  /**
   * Manages a reusable pool of {@code byte[]} buffers.
   */
  public static final class Bytes {

    /** Make no instances. */
    private Bytes() {
      throw new AssertionError();
    }

    private static final ThreadLocal<Deque<SoftReference<byte[]>>> buffers = ThreadLocal.withInitial(ArrayDeque::new);

    //
    // Various statistics
    //
    private static final AtomicLong creates = new AtomicLong();
    private static final AtomicLong uses = new AtomicLong();
    private static final AtomicLong zeroFills = new AtomicLong();
    private static final AtomicLong collected = new AtomicLong();

    /**
     * Gets a {@code byte[]} of length {@link BufferManager#BUFFER_SIZE} that may
     * be temporarily used for any purpose.  Once done with the buffer,
     * {@link Bytes#release(byte[], int)} should be called, this is best accomplished
     * in a {@code finally} block.
     * The buffer is not necessarily zero-filled and may contain data from a previous use.
     */
    public static byte[] get() {
      uses.getAndIncrement();
      Deque<SoftReference<byte[]>> deque = buffers.get();
      while (true) {
        SoftReference<byte[]> bufferRef = deque.pollFirst();
        if (bufferRef != null) {
          byte[] buffer = bufferRef.get();
          if (buffer != null) {
            return buffer;
          }
          collected.getAndIncrement();
        } else {
          creates.getAndIncrement();
          return new byte[BUFFER_SIZE];
        }
      }
    }

    /**
     * Releases a {@code byte[]} that was obtained by a call to
     * {@link Bytes#get()}.  A buffer must not be released more than once.
     *
     * @param  buffer       the {@code byte[]} to release
     * @param  zeroFillLen  the number of elements at the beginning of the buffer to zero-fill.
     *                      Use {@code 0} to skip zero filling or {@link BufferManager#BUFFER_SIZE}
     *                      to zero-fill the entire buffer.
     */
    public static void release(byte[] buffer, int zeroFillLen) {
      if (buffer.length != BUFFER_SIZE) {
        throw new IllegalArgumentException();
      }
      if (zeroFillLen < 0) {
        throw new IllegalArgumentException("zeroFillLen < 0:" + zeroFillLen);
      }
      if (zeroFillLen > BUFFER_SIZE) {
        throw new IllegalArgumentException("zeroFillLen > BUFFER_SIZE (" + BUFFER_SIZE + "):" + zeroFillLen);
      }
      Deque<SoftReference<byte[]>> deque = buffers.get();
      assert !inQueue(deque, buffer); // Error if already in the buffer list
      if (zeroFillLen > 0) {
        zeroFills.getAndIncrement();
        Arrays.fill(buffer, 0, zeroFillLen, (byte) 0);
      }
      deque.addFirst(new SoftReference<>(buffer));
    }

    private static boolean inQueue(Iterable<SoftReference<byte[]>> myBytes, byte[] buffer) {
      for (SoftReference<byte[]> inQueue : myBytes) {
        if (inQueue.get() == buffer) {
          return true;
        }
      }
      return false;
    }

    /**
     * Gets the number of {@code byte[]} buffers instantiated.
     */
    public static long getBufferCreates() {
      return creates.get();
    }

    /**
     * Gets the number of times {@code byte[]} buffers have been used.
     */
    public static long getBufferUses() {
      return uses.get();
    }

    /**
     * Gets the number of times {@code byte[]} buffers have been at least partially zero-filled on release.
     */
    public static long getBufferZeroFills() {
      return zeroFills.get();
    }

    /**
     * Gets the number of {@code byte[]} buffers detected to have been garbage collected.
     */
    public static long getBuffersCollected() {
      return collected.get();
    }
  }

  /**
   * Manages a reusable pool of {@code char[]} buffers.
   */
  public static final class Chars {

    /** Make no instances. */
    private Chars() {
      throw new AssertionError();
    }

    private static final ThreadLocal<Deque<SoftReference<char[]>>> buffers = ThreadLocal.withInitial(ArrayDeque::new);

    //
    // Various statistics
    //
    private static final AtomicLong creates = new AtomicLong();
    private static final AtomicLong uses = new AtomicLong();
    private static final AtomicLong zeroFills = new AtomicLong();
    private static final AtomicLong collected = new AtomicLong();

    /**
     * Gets a {@code char[]} of length {@link BufferManager#BUFFER_SIZE} that may
     * be temporarily used for any purpose.  Once done with the buffer,
     * {@link Chars#release(char[], int)} should be called, this is best accomplished
     * in a {@code finally} block.
     * The buffer is not necessarily zero-filled and may contain data from a previous use.
     */
    public static char[] get() {
      uses.getAndIncrement();
      Deque<SoftReference<char[]>> deque = buffers.get();
      while (true) {
        SoftReference<char[]> bufferRef = deque.pollFirst();
        if (bufferRef != null) {
          char[] buffer = bufferRef.get();
          if (buffer != null) {
            return buffer;
          }
          collected.getAndIncrement();
        } else {
          creates.getAndIncrement();
          return new char[BUFFER_SIZE];
        }
      }
    }

    /**
     * Releases a {@code char[]} that was obtained by a call to
     * {@link Chars#get()}.  A buffer must not be released more than once.
     *
     * @param  buffer       the {@code char[]} to release
     * @param  zeroFillLen  the number of elements at the beginning of the buffer to zero-fill.
     *                      Use {@code 0} to skip zero filling or {@link BufferManager#BUFFER_SIZE}
     *                      to zero-fill the entire buffer.
     */
    public static void release(char[] buffer, int zeroFillLen) {
      if (buffer.length != BUFFER_SIZE) {
        throw new IllegalArgumentException();
      }
      if (zeroFillLen < 0) {
        throw new IllegalArgumentException("zeroFillLen < 0:" + zeroFillLen);
      }
      if (zeroFillLen > BUFFER_SIZE) {
        throw new IllegalArgumentException("zeroFillLen > BUFFER_SIZE (" + BUFFER_SIZE + "):" + zeroFillLen);
      }
      Deque<SoftReference<char[]>> deque = buffers.get();
      assert !inQueue(deque, buffer); // Error if already in the buffer list
      if (zeroFillLen > 0) {
        zeroFills.getAndIncrement();
        Arrays.fill(buffer, 0, zeroFillLen, (char) 0);
      }
      deque.addFirst(new SoftReference<>(buffer));
    }

    private static boolean inQueue(Iterable<SoftReference<char[]>> myChars, char[] buffer) {
      for (SoftReference<char[]> inQueue : myChars) {
        if (inQueue.get() == buffer) {
          return true;
        }
      }
      return false;
    }

    /**
     * Gets the number of {@code char[]} buffers instantiated.
     */
    public static long getBufferCreates() {
      return creates.get();
    }

    /**
     * Gets the number of times {@code char[]} buffers have been used.
     */
    public static long getBufferUses() {
      return uses.get();
    }

    /**
     * Gets the number of times {@code char[]} buffers have been at least partially zero-filled on release.
     */
    public static long getBufferZeroFills() {
      return zeroFills.get();
    }

    /**
     * Gets the number of {@code char[]} buffers detected to have been garbage collected.
     */
    public static long getBuffersCollected() {
      return collected.get();
    }
  }

  /**
   * @deprecated  Please use {@link Bytes#get()} directly.
   */
  @Deprecated(forRemoval = false)
  public static byte[] getBytes() {
    return Bytes.get();
  }

  /**
   * @deprecated  Please use {@link Chars#get()} directly.
   */
  @Deprecated(forRemoval = false)
  public static char[] getChars() {
    return Chars.get();
  }

  /**
   * @deprecated  May obtain greater performance by avoiding zero fill on non-sensitive data.
   *
   * @see  Bytes#release(byte[], int)
   */
  @Deprecated(forRemoval = false)
  public static void release(byte[] buffer) {
    Bytes.release(buffer, BUFFER_SIZE);
  }

  /**
   * @deprecated  May obtain greater performance by zero filling only the portion of the array used.
   *
   * @see  Bytes#release(byte[], int)
   */
  @Deprecated(forRemoval = false)
  public static void release(byte[] buffer, boolean zeroFill) {
    Bytes.release(buffer, zeroFill ? BUFFER_SIZE : 0);
  }

  /**
   * @deprecated  May obtain greater performance by avoiding zero fill on non-sensitive data.
   *
   * @see  Chars#release(char[], int)
   */
  @Deprecated(forRemoval = false)
  public static void release(char[] buffer) {
    Chars.release(buffer, BUFFER_SIZE);
  }

  /**
   * @deprecated  May obtain greater performance by zero filling only the portion of the array used.
   *
   * @see  Chars#release(char[], int)
   */
  @Deprecated(forRemoval = false)
  public static void release(char[] buffer, boolean zeroFill) {
    Chars.release(buffer, zeroFill ? BUFFER_SIZE : 0);
  }

  /**
   * @deprecated  Please use {@link Bytes#getBufferCreates()} directly.
   */
  @Deprecated(forRemoval = true)
  public static long getByteBufferCreates() {
    return Bytes.getBufferCreates();
  }

  /**
   * @deprecated  Please use {@link Bytes#getBufferUses()} directly.
   */
  @Deprecated(forRemoval = true)
  public static long getByteBufferUses() {
    return Bytes.getBufferUses();
  }

  /**
   * @deprecated  Please use {@link Bytes#getBufferZeroFills()} directly.
   */
  @Deprecated(forRemoval = true)
  public static long getByteBufferZeroFills() {
    return Bytes.getBufferZeroFills();
  }

  /**
   * @deprecated  Please use {@link Bytes#getBuffersCollected()} directly.
   */
  @Deprecated(forRemoval = true)
  public static long getByteBuffersCollected() {
    return Bytes.getBuffersCollected();
  }

  /**
   * @deprecated  Please use {@link Chars#getBufferCreates()} directly.
   */
  @Deprecated(forRemoval = true)
  public static long getCharBufferCreates() {
    return Chars.getBufferCreates();
  }

  /**
   * @deprecated  Please use {@link Chars#getBufferUses()} directly.
   */
  @Deprecated(forRemoval = true)
  public static long getCharBufferUses() {
    return Chars.getBufferUses();
  }

  /**
   * @deprecated  Please use {@link Chars#getBufferZeroFills()} directly.
   */
  @Deprecated(forRemoval = true)
  public static long getCharBufferZeroFills() {
    return Chars.getBufferZeroFills();
  }

  /**
   * @deprecated  Please use {@link Chars#getBuffersCollected()} directly.
   */
  @Deprecated(forRemoval = true)
  public static long getCharBuffersCollected() {
    return Chars.getBuffersCollected();
  }
}
