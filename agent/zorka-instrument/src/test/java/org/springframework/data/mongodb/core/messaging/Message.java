package org.springframework.data.mongodb.core.messaging;

/** Test stub named as Spring Data MongoDB's message. */
public interface Message<S, T> {

    T getBody();

    MessageProperties getProperties();

    /** Where the event comes from. */
    class MessageProperties {

        private final String databaseName;
        private final String collectionName;

        public MessageProperties(String databaseName, String collectionName) {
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
}
