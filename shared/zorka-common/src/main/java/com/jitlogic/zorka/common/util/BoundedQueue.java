/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.common.util;

import java.util.AbstractQueue;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedTransferQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * A queue of limited length between application threads and an agent thread. {@link #offer(Object)} takes no lock and
 * never parks its caller, unlike that of {@link java.util.concurrent.ArrayBlockingQueue}: on JDK 25 a virtual thread
 * can miss the wake-up of an untimed park that follows a timed one (JDK-8369227), and one such thread waiting for a
 * shared lock stops every thread behind it, that is every request of the application.
 * <p>
 * A slot is taken before its item is queued and freed after the item has left, so there are never more items than
 * slots; {@link #size()} may count an item a moment before it can be taken.
 */
public class BoundedQueue<T> extends AbstractQueue<T> implements BlockingQueue<T> {

    private final int capacity;

    /** Free slots. */
    private final Semaphore slots;

    /** Not extended but used: its own methods call each other, which would free slots twice. */
    private final LinkedTransferQueue<T> items = new LinkedTransferQueue<T>();

    public BoundedQueue(int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be at least 1, got " + capacity);
        }
        this.capacity = capacity;
        this.slots = new Semaphore(capacity);
    }

    /** Queues an item for which a slot is taken; gives the slot back when that fails. */
    private void enqueue(T item) {
        boolean queued = false;
        try {
            queued = items.offer(item);
        } finally {
            if (!queued) {
                slots.release();
            }
        }
    }

    private T freeSlotOf(T item) {
        if (item != null) {
            slots.release();
        }
        return item;
    }

    @Override
    public boolean offer(T item) {
        if (!slots.tryAcquire()) {
            return false;
        }
        enqueue(item);
        return true;
    }

    /** Parks the caller while the queue is full: not for application threads that may be virtual. */
    @Override
    public boolean offer(T item, long timeout, TimeUnit unit) throws InterruptedException {
        if (!slots.tryAcquire(timeout, unit)) {
            return false;
        }
        enqueue(item);
        return true;
    }

    /** Parks the caller while the queue is full: not for application threads that may be virtual. */
    @Override
    public void put(T item) throws InterruptedException {
        slots.acquire();
        enqueue(item);
    }

    @Override
    public T take() throws InterruptedException {
        return freeSlotOf(items.take());
    }

    @Override
    public T poll() {
        return freeSlotOf(items.poll());
    }

    @Override
    public T poll(long timeout, TimeUnit unit) throws InterruptedException {
        return freeSlotOf(items.poll(timeout, unit));
    }

    @Override
    public T peek() {
        return items.peek();
    }

    @Override
    public int drainTo(Collection<? super T> target) {
        return drainTo(target, Integer.MAX_VALUE);
    }

    /** Takes no more than were queued at the call, so that busy producers cannot keep it going. */
    @Override
    public int drainTo(Collection<? super T> target, int max) {
        int limit = Math.min(max, size());
        int n = 0;
        T item;
        while (n < limit && (item = poll()) != null) {
            target.add(item);
            n++;
        }
        return n;
    }

    @Override
    public int size() {
        return capacity - slots.availablePermits();
    }

    @Override
    public int remainingCapacity() {
        return slots.availablePermits();
    }

    /** Read-only: removing an item through it would not free its slot. */
    @Override
    public Iterator<T> iterator() {
        return Collections.unmodifiableCollection(items).iterator();
    }
}
