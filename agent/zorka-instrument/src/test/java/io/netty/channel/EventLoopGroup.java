package io.netty.channel;

import io.netty.util.concurrent.EventExecutor;

/** Test stub under Netty's name: a group is {@code Iterable<EventExecutor>}. */
public interface EventLoopGroup extends Iterable<EventExecutor> {
}
