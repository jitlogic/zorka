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
package com.jitlogic.zorka.instrument.jms;

/**
 * View of a {@code javax.jms.Message} or {@code jakarta.jms.Message} for {@code Dyn.as}. Public, and only JDK types:
 * generated glue cannot implement a non-public interface from another runtime package.
 */
public interface JmsMessage {

    /** @return true if the message has a property of that name */
    boolean propertyExists(String name);

    /** @return value of a string property, or null */
    String getStringProperty(String name);

    /** @return value of a property of any type, or null */
    Object getObjectProperty(String name);

    /** Sets a string property of the message. */
    void setStringProperty(String name, String value);

    /** @return {@code JMSRedelivered} */
    boolean getJMSRedelivered();

    /** @return {@code JMSDestination} (a {@code Destination}), or null */
    Object getJMSDestination();

    /** @return {@code JMSMessageID}, or null */
    String getJMSMessageID();
}
