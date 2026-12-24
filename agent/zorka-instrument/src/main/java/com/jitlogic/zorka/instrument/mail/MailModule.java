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
package com.jitlogic.zorka.instrument.mail;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.instrument.agent.TracerModule;

/**
 * Outgoing mail (Module {@code mail}, Probe Group {@code mail}): one {@code mail} Span and one record of
 * {@code mail.client.operation.duration} per outermost send through Spring's {@code MailSender} or
 * {@code Transport} of Jakarta Mail and Java Mail ({@link MailProbes}), with the SMTP server but nothing of the
 * message.
 */
public class MailModule extends AgentModule {

    public MailModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tracer = ctx.require(TracerModule.class);
        ProbeGroup group = ctx.group("mail");
        new MailProbes(ctx, group, tracer).register();
    }
}
