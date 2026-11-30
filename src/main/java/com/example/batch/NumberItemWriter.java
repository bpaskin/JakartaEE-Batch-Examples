package com.example.batch;

import jakarta.batch.api.chunk.AbstractItemWriter;
import jakarta.batch.runtime.context.JobContext;
import jakarta.batch.runtime.context.StepContext;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import java.util.List;
import java.util.logging.Logger;

@Named("numberItemWriter")
@Dependent
public class NumberItemWriter extends AbstractItemWriter {

    private static final Logger LOGGER = Logger.getLogger(NumberItemWriter.class.getName());

    @Inject
    private JobContext jobContext;

    @Inject
    private StepContext stepContext;

    @Override
    public void writeItems(List<Object> items) {
        LOGGER.info(() -> "Execution " + jobContext.getExecutionId() + " "
            + stepContext.getStepName() + " wrote " + items);
    }
}
