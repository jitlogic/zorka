package org.hibernate.internal;

/** Test fake: its context is a temporary one that holds nothing. */
public class StatelessSessionImpl extends AbstractSharedSessionContract {

    @Override
    public void load(int entities) {
    }

    @Override
    public void close() {
        super.close();
    }
}
