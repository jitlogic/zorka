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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.messaging.pulsar;

/**
 * View of a pulsar-client {@code org.apache.pulsar.client.api.Message} for {@code Dyn.as} (consumer side). Public,
 * and only JDK types: generated glue cannot implement a non-public interface from another runtime package.
 */
public interface PulsarMessage {

    /** @return a property of the message, or null */
    String getProperty(String name);

    /** @return the topic the message came from (a partition's own name for a partitioned topic) */
    String getTopicName();

    /** @return how often the message was delivered before */
    int getRedeliveryCount();

    /** @return the message id ({@code toString()} is its text form) */
    Object getMessageId();
}
