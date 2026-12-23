package org.hibernate.internal;

/** Test fake: {@code close()} goes through the shared part. */
public class SessionImpl extends AbstractSharedSessionContract {

    @Override
    public void close() {
        closeWithoutOpenChecks();
    }

    private void closeWithoutOpenChecks() {
        super.close();
    }
}
