package com.example.feignapp;

import feign.Response;

import java.io.IOException;

/** What a fixture client answers. */
public interface Answer {
    Response get() throws IOException;
}
