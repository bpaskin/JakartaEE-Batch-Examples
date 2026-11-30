package com.example.batch;

import jakarta.batch.api.BatchProperty;
import jakarta.batch.api.chunk.ItemProcessor;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import jakarta.inject.Named;

@Named("numberPowerProcessor")
@Dependent
public class NumberPowerProcessor implements ItemProcessor {

    @Inject
    @BatchProperty(name = "exponent")
    private Integer exponent;

    @Override
    public Integer processItem(Object item) {
        return (int) Math.pow((Integer) item, exponent);
    }
}
