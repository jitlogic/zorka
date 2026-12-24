package io.lettuce.core.output;

public class CommandOutput {

    private String error;

    public void setError(String error) {
        this.error = error;
    }

    public boolean hasError() {
        return error != null;
    }

    public String getError() {
        return error;
    }
}
