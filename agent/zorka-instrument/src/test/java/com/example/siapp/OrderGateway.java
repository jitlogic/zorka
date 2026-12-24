package com.example.siapp;

/** A messaging gateway interface. */
public interface OrderGateway extends BaseGateway {

    String process(String order);

    void submit(String order);
}
