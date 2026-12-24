package com.mongodb;

/** Test stub named as the driver's namespace of a collection. */
public final class MongoNamespace {

    private final String databaseName;
    private final String collectionName;

    public MongoNamespace(String databaseName, String collectionName) {
        this.databaseName = databaseName;
        this.collectionName = collectionName;
    }

    public String getDatabaseName() {
        return databaseName;
    }

    public String getCollectionName() {
        return collectionName;
    }
}
