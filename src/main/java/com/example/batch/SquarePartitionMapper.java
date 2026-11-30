package com.example.batch;

import jakarta.batch.api.BatchProperty;
import jakarta.batch.api.partition.PartitionMapper;
import jakarta.batch.api.partition.PartitionPlan;
import jakarta.batch.api.partition.PartitionPlanImpl;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import java.util.Properties;

@Named("squarePartitionMapper")
@Dependent
public class SquarePartitionMapper implements PartitionMapper {

    @Inject
    @BatchProperty(name = "count")
    private Integer count;

    @Override
    public PartitionPlan mapPartitions() {
        int partitionCount = count > 1 ? 2 : 1;
        Properties[] partitionProperties = new Properties[partitionCount];
        for (int partition = 0; partition < partitionCount; partition++) {
            int firstNumber = partition * count / partitionCount + 1;
            int lastNumber = (partition + 1) * count / partitionCount;

            Properties range = new Properties();
            range.setProperty("firstNumber", Integer.toString(firstNumber));
            range.setProperty("lastNumber", Integer.toString(lastNumber));
            partitionProperties[partition] = range;
        }

        PartitionPlanImpl plan = new PartitionPlanImpl();
        plan.setPartitions(partitionCount);
        plan.setThreads(partitionCount);
        plan.setPartitionProperties(partitionProperties);
        return plan;
    }
}
