package com.example.springdataapp;

/** Another repository, called from a custom method of {@link ItemRepository}. */
public interface OrderRepository {

    Object findByItem(Object item);
}
