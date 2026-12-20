package com.example.webflux;

import io.netty.channel.EventLoopGroup;
import io.netty.util.concurrent.EventExecutor;
import io.netty.util.concurrent.SingleThreadEventExecutor;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** A loop group of executors named {@code <prefix>-<n>} (not started threads), with settable pending tasks. */
public final class FakeLoopGroup implements EventLoopGroup {

    private final List<EventExecutor> loops = new ArrayList<EventExecutor>();

    public FakeLoopGroup(String prefix, int... pending) {
        for (int i = 0; i < pending.length; i++) {
            Thread t = prefix != null ? new Thread(() -> { }, prefix + "-" + (i + 1)) : null;
            loops.add(new SingleThreadEventExecutor(t, pending[i]));
        }
    }

    public void pending(int index, int pending) {
        ((SingleThreadEventExecutor) loops.get(index)).pending(pending);
    }

    @Override
    public Iterator<EventExecutor> iterator() {
        return loops.iterator();
    }
}
