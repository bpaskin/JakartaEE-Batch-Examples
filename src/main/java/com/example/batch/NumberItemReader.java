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
    @BatchProperty(name = "count")
    private Integer count;

    @Inject
    @BatchProperty(name = "rangeStartPercent")
    private Integer rangeStartPercent;

    @Inject
    @BatchProperty(name = "rangeEndPercent")
    private Integer rangeEndPercent;

    private int lastRead;
    private int lastNumber;

    @Override
    public void open(Serializable checkpoint) {
        lastNumber = count * rangeEndPercent / 100;
        lastRead = checkpoint == null ? count * rangeStartPercent / 100 : (Integer) checkpoint;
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
