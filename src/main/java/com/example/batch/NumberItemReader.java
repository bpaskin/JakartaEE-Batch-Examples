package com.example.batch;

import jakarta.batch.api.BatchProperty;
import jakarta.batch.api.chunk.AbstractItemReader;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import java.io.Serializable;

@Named("numberItemReader")
@Dependent
public class NumberItemReader extends AbstractItemReader {

    @Inject
    @BatchProperty(name = "firstNumber")
    private Integer firstNumber;

    @Inject
    @BatchProperty(name = "lastNumber")
    private Integer lastNumber;

    private int lastRead;

    @Override
    public void open(Serializable checkpoint) {
        lastRead = checkpoint == null ? firstNumber - 1 : (Integer) checkpoint;
    }

    @Override
    public Integer readItem() throws InterruptedException {
        if (lastRead >= lastNumber) {
            return null;
        }
        // Pace the sample so a stop request can be observed at a chunk boundary.
        Thread.sleep(125);
        return ++lastRead;
    }

    @Override
    public Integer checkpointInfo() {
        return lastRead;
    }
}
