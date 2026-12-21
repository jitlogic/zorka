package com.example.okhttp;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Response;

import java.io.IOException;
import java.util.List;

/** An application callback recording what it was called with into the given list. */
public class RecordingCallback implements Callback {
    private final List<Object> calls;

    public RecordingCallback(List<Object> calls) {
        this.calls = calls;
    }

    @Override
    public void onFailure(Call call, IOException e) {
        calls.add(e);
    }

    @Override
    public void onResponse(Call call, Response response) {
        calls.add(response);
    }
}
