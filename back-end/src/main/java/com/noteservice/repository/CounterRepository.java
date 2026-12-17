package com.noteservice.repository;

public interface CounterRepository {
    long nextId(String entityName);
}
