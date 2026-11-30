package com.example.batch;

import jakarta.batch.api.AbstractBatchlet;
import jakarta.batch.api.BatchProperty;
import jakarta.batch.runtime.context.JobContext;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import java.util.logging.Logger;

@Named("greetingBatchlet")
@Dependent
public class GreetingBatchlet extends AbstractBatchlet {

    private static final Logger LOGGER = Logger.getLogger(GreetingBatchlet.class.getName());

    @Inject
    @BatchProperty(name = "name")
    private String name;

    @Inject
    @BatchProperty(name = "count")
    private String count;

    @Inject
    private JobContext jobContext;

    private volatile boolean stopping;

    @Override
    public String process() throws Exception {
        int total = Integer.parseInt(count);
        for (int i = 1; i <= total && !stopping; i++) {
            LOGGER.info("Execution " + jobContext.getExecutionId() + ": Hello, " + name
                + "! (" + i + "/" + total + ")");
            // A short delay makes the asynchronous execution easy to observe.
            Thread.sleep(250);
        }
        if (stopping) {
            return "STOPPED";
        }
        return resultMessage(name, total);
    }

    static String resultMessage(String name, int count) {
        return "Greeted " + name + " " + count + " time(s).";
    }

    @Override
    public void stop() {
        stopping = true;
    }
}
