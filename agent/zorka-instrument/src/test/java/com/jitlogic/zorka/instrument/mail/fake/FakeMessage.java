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
package com.jitlogic.zorka.instrument.mail.fake;

/**
 * A message of which only {@code getSession()} may be called: every other method counts its calls and throws.
 */
public class FakeMessage {

    public static final String RECIPIENT = "seed-recipient@example.org";
    public static final String SUBJECT = "seed-subject-7c1f";
    public static final String BODY = "seed-body-93ab";

    private final FakeSession session;
    private int forbiddenCalls;

    public FakeMessage(FakeSession session) {
        this.session = session;
    }

    public FakeSession getSession() {
        return session;
    }

    /** @return how often a method other than {@link #getSession()} was called */
    public int forbiddenCalls() {
        return forbiddenCalls;
    }

    public String getSubject() {
        throw forbidden(SUBJECT);
    }

    public Object getContent() {
        throw forbidden(BODY);
    }

    public Object[] getAllRecipients() {
        throw forbidden(RECIPIENT);
    }

    public Object[] getFrom() {
        throw forbidden(RECIPIENT);
    }

    @Override
    public String toString() {
        throw forbidden(RECIPIENT + " " + SUBJECT + " " + BODY);
    }

    @Override
    public int hashCode() {
        throw forbidden("hashCode");
    }

    @Override
    public boolean equals(Object o) {
        throw forbidden("equals");
    }

    private IllegalStateException forbidden(String what) {
        forbiddenCalls++;
        return new IllegalStateException(what);
    }
}
