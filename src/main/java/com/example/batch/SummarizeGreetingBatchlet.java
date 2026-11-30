package com.example.batch;

import jakarta.batch.api.AbstractBatchlet;
import jakarta.batch.api.BatchProperty;
import jakarta.batch.runtime.context.JobContext;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import java.util.logging.Logger;

@Named("summarizeGreetingBatchlet")
@Dependent
public class SummarizeGreetingBatchlet extends AbstractBatchlet {

    private static final Logger LOGGER = Logger.getLogger(SummarizeGreetingBatchlet.class.getName());

    @Inject
    @BatchProperty(name = "name")
    private String name;

    @Inject
    @BatchProperty(name = "count")
    private Integer count;

    @Inject
    private JobContext jobContext;

    @Override
    public String process() {
        String result = GreetingBatchlet.resultMessage(name, count);
        LOGGER.info(() -> "Execution " + jobContext.getExecutionId() + ": " + result);
        jobContext.setExitStatus(result);
        return result;
    }
}
