package org.hibernate.engine.internal;

import org.hibernate.engine.spi.PersistenceContext;

/** Test fake: counts the entities it holds. */
public class StatefulPersistenceContext implements PersistenceContext {

    private int entities;

    public void add(int count) {
        entities += count;
    }

    @Override
    public int getNumberOfManagedEntities() {
        return entities;
    }

    public void clear() {
        entities = 0;
    }
}
