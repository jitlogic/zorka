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

import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;

import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarProbeKit.CONSUMER_TYPE;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarProbeKit.MESSAGE_LISTENER;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarProbeKit.MESSAGE_TYPE;

/**
 * The Spring Pulsar listener Probes of {@code messaging/pulsar}, for spring-pulsar ({@code org.springframework.pulsar})
 * and its Apache successor ({@code org.apache.pulsar.spring}, Probes {@code *_APACHE}), side by side:
 * <ul>
 *   <li>{@code SPRING_PULSAR_LISTENER}: {@code received(Consumer, Message, Acknowledgement)} of a
 *       {@code MessageListener} implementation (the {@code @PulsarListener} record adapter): a {@code process} root
 *       per message.</li>
 *   <li>{@code SPRING_PULSAR_BATCH_LISTENER}: {@code received(Consumer, List[, Acknowledgement])} of a
 *       {@code PulsarBatchMessageListener}: one {@code process} root per batch.</li>
 * </ul>
 * All share the guard of {@code PULSAR_LISTENER}: nested {@code received} calls are one trace.
 */
final class SpringPulsarProbes {

    static final String SPRING = "org.springframework.pulsar";
    static final String APACHE = "org.apache.pulsar.spring";

    private final PulsarProbeKit k;

    SpringPulsarProbes(PulsarProbeKit kit) {
        this.k = kit;
    }

    void register(ProbeGroup group) {
        register(group, SPRING, "");
        register(group, APACHE, "_APACHE");
    }

    private void register(ProbeGroup group, String ns, String suffix) {
        Spy spy = k.spy;
        String ack = ns + ".listener.Acknowledgement";
        String batchListener = ns + ".listener.PulsarBatchMessageListener";
        group.add(
            k.listener("SPRING_PULSAR_LISTENER" + suffix, false,
                spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, MESSAGE_LISTENER, "received", "void", CONSUMER_TYPE,
                    MESSAGE_TYPE, ack, Spy.SM_NOARGS)),
            k.listener("SPRING_PULSAR_BATCH_LISTENER" + suffix, true,
                spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, batchListener, "received", "void", CONSUMER_TYPE,
                    "java.util.List", Spy.SM_NOARGS),
                spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, batchListener, "received", "void", CONSUMER_TYPE,
                    "java.util.List", ack, Spy.SM_NOARGS)));
    }
}
