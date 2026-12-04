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

import com.aoapps.lang.i18n.ThreadLocale;
import java.util.ServiceLoader;
import java.util.concurrent.Callable;

/**
 * Wraps tasks on the submitting thread before submission to an executor/scheduler.
 * The wrappers are then invoked on the worker thread before invoking the task.
 *
 * <p>This can be used for any purpose, but our immediate motivation is to copy selected {@link ThreadLocal} from
 * the caller thread to the worker thread, such as {@link ThreadLocale}.</p>
 *
 * <p>Implementations are loaded by {@link ServiceLoader}.</p>
 */
public interface TaskWrapper {

  /**
   * Wraps the given callable.
   */
  <V> Callable<V> wrap(Callable<V> callable);

  /**
   * Wraps the given runnable.
   */
  Runnable wrap(Runnable runnable);
}
