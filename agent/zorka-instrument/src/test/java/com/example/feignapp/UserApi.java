package com.example.feignapp;

/** A Feign interface. */
public interface UserApi {
    String user(String id);
}
