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

package com.aoapps.lang.concurrent;

import java.util.Arrays;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.concurrent.Callable;

/**
 * Manages the set of all registered {@link TaskWrapper}.
 *
 * @author  AO Industries, Inc.
 */
public final class TaskWrappers {

  /** Make no instances. */
  private TaskWrappers() {
    throw new AssertionError();
  }

  private static final Object taskWrappersLock = new Object();

  /**
   * Using array for maximum iteration performance since is in tight loops.
   */
  @SuppressWarnings("VolatileArrayField")
  private static volatile TaskWrapper[] taskWrappers = new TaskWrapper[0];

  /**
   * Registers a new task wrapper.
   */
  public static void register(TaskWrapper taskWrapper) {
    Objects.requireNonNull(taskWrapper);
    synchronized (taskWrappersLock) {
      TaskWrapper[] newTaskWrappers = Arrays.copyOf(taskWrappers, taskWrappers.length + 1);
      newTaskWrappers[newTaskWrappers.length - 1] = taskWrapper;
      taskWrappers = newTaskWrappers;
    }
  }

  /**
   * Wraps the given callable with the all registered {@link TaskWrapper}.
   */
  public static <V> Callable<V> wrap(Callable<V> callable) {
    for (TaskWrapper taskWrapper : taskWrappers) {
      callable = taskWrapper.wrap(callable);
    }
    return callable;
  }

  /**
   * Wraps the given runnable with the all registered {@link TaskWrapper}.
   */
  public static Runnable wrap(Runnable runnable) {
    for (TaskWrapper taskWrapper : taskWrappers) {
      runnable = taskWrapper.wrap(runnable);
    }
    return runnable;
  }

  static {
    for (TaskWrapperInitializer initializer : ServiceLoader.load(TaskWrapperInitializer.class)) {
      initializer.run();
    }
  }
}
