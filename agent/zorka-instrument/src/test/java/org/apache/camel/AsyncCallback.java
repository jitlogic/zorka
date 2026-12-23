package org.apache.camel;

public interface AsyncCallback {
    void done(boolean doneSync);
}
