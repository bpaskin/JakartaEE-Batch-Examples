package com.example.batch;

import jakarta.batch.operations.JobExecutionNotRunningException;
import jakarta.batch.operations.JobOperator;
import jakarta.batch.operations.NoSuchJobExecutionException;
import jakarta.batch.runtime.BatchStatus;
import jakarta.batch.runtime.JobExecution;
import jakarta.batch.runtime.Metric;
import jakarta.batch.runtime.StepExecution;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import java.net.URI;
import java.util.Date;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

@Path("/jobs")
@Produces(MediaType.APPLICATION_JSON)
@RequestScoped
public class JobResource {

    private static final String GREETING_JOB = "greetingJob";
    private static final String CHUNK_JOB = "numberChunkJob";
    private static final EnumSet<BatchStatus> TERMINAL = EnumSet.of(
        BatchStatus.COMPLETED, BatchStatus.FAILED, BatchStatus.STOPPED, BatchStatus.ABANDONED);

    @Inject
    private JobOperator jobs;

    @POST
    public Response start(@QueryParam("name") @DefaultValue("World") String name,
            @QueryParam("count") @DefaultValue("5") String count,
            @Context UriInfo uriInfo) {
        return startGreeting(name, count, uriInfo);
    }

    @POST
    @Path("/greeting/start")
    public Response startGreeting(@QueryParam("name") @DefaultValue("World") String name,
            @QueryParam("count") @DefaultValue("5") String count,
            @Context UriInfo uriInfo) {
        String recipient = name.strip();
        if (recipient.isEmpty() || recipient.length() > 80
                || recipient.codePoints().anyMatch(Character::isISOControl)) {
            throw error(400, "name must contain 1 to 80 characters without control characters");
        }

        Properties parameters = new Properties();
        parameters.setProperty("name", recipient);
        parameters.setProperty("count", validatedCount(count));
        return accepted(uriInfo, GREETING_JOB, jobs.start(GREETING_JOB, parameters));
    }

    @POST
    @Path("/greeting/{executionId}/stop")
    public Response stopGreeting(@PathParam("executionId") long executionId, @Context UriInfo uriInfo) {
        return stop(GREETING_JOB, executionId, uriInfo);
    }

    @POST
    @Path("/chunk/start")
    public Response startChunk(@QueryParam("count") @DefaultValue("12") String count,
            @Context UriInfo uriInfo) {
        Properties parameters = new Properties();
        parameters.setProperty("count", validatedCount(count));
        return accepted(uriInfo, CHUNK_JOB, jobs.start(CHUNK_JOB, parameters));
    }

    @POST
    @Path("/chunk/{executionId}/stop")
    public Response stopChunk(@PathParam("executionId") long executionId, @Context UriInfo uriInfo) {
        return stop(CHUNK_JOB, executionId, uriInfo);
    }

    @GET
    @Path("/{executionId}")
    public Response status(@PathParam("executionId") long executionId) {
        try {
            JobExecution execution = jobs.getJobExecution(executionId);
            BatchStatus batchStatus = execution.getBatchStatus();
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("executionId", execution.getExecutionId());
            result.put("jobName", execution.getJobName());
            result.put("batchStatus", batchStatus.name());
            result.put("exitStatus", execution.getExitStatus());
            result.put("finished", TERMINAL.contains(batchStatus));
            result.put("createTime", timestamp(execution.getCreateTime()));
            result.put("startTime", timestamp(execution.getStartTime()));
            result.put("endTime", timestamp(execution.getEndTime()));
            Properties jobParameters = execution.getJobParameters();
            Map<String, String> parameters = new TreeMap<>();
            for (String name : jobParameters.stringPropertyNames()) {
                parameters.put(name, jobParameters.getProperty(name));
            }
            result.put("parameters", parameters);
            result.put("steps", stepResults(executionId));
            return Response.ok(result).header("Cache-Control", "no-store").build();
        } catch (NoSuchJobExecutionException e) {
            throw unknownExecution(executionId);
        }
    }

    private Response stop(String jobName, long executionId, UriInfo uriInfo) {
        try {
            JobExecution execution = jobs.getJobExecution(executionId);
            if (!jobName.equals(execution.getJobName())) {
                throw unknownExecution(executionId);
            }
            if (execution.getBatchStatus() != BatchStatus.STOPPING) {
                try {
                    jobs.stop(executionId);
                } catch (JobExecutionNotRunningException e) {
                    if (jobs.getJobExecution(executionId).getBatchStatus() != BatchStatus.STOPPING) {
                        throw error(409, "Job execution " + executionId + " is no longer running");
                    }
                }
            }
            return accepted(uriInfo, jobName, executionId);
        } catch (NoSuchJobExecutionException e) {
            throw unknownExecution(executionId);
        }
    }

    private static String validatedCount(String countParameter) {
        try {
            int count = Integer.parseInt(countParameter);
            if (count >= 1 && count <= 100) {
                return Integer.toString(count);
            }
        } catch (NumberFormatException e) {
            // Out-of-range and malformed counts use the same response.
        }
        throw error(400, "count must be an integer between 1 and 100");
    }

    private static Response accepted(UriInfo uriInfo, String jobName, long executionId) {
        URI statusUrl = uriInfo.getBaseUriBuilder().path(JobResource.class)
            .path(Long.toString(executionId)).build();
        return Response.accepted(Map.of(
            "executionId", executionId,
            "jobName", jobName,
            "statusUrl", statusUrl.toString()))
            .location(statusUrl)
            .header("Cache-Control", "no-store")
            .build();
    }

    private List<Map<String, Object>> stepResults(long executionId) {
        List<StepExecution> executions;
        try {
            executions = jobs.getStepExecutions(executionId);
        } catch (NullPointerException e) {
            StackTraceElement[] trace = e.getStackTrace();
            String libertyComparator = "com.ibm.jbatch.container.services.impl."
                + "MemoryPersistenceManagerImpl$StepExecutionStartDateComparator";
            if (trace.length == 0 || !libertyComparator.equals(trace[0].getClassName())) {
                throw e;
            }
            // Liberty's in-memory repository can sort step executions before their start times are set.
            return List.of();
        }
        return executions.stream().map(JobResource::step).toList();
    }

    private static Map<String, Object> step(StepExecution execution) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("stepName", execution.getStepName());
        result.put("batchStatus", execution.getBatchStatus().name());
        result.put("exitStatus", execution.getExitStatus());
        result.put("startTime", timestamp(execution.getStartTime()));
        result.put("endTime", timestamp(execution.getEndTime()));
        Map<String, Long> metrics = new TreeMap<>();
        for (Metric metric : execution.getMetrics()) {
            metrics.put(metric.getType().name(), metric.getValue());
        }
        result.put("metrics", metrics);
        return result;
    }

    private static String timestamp(Date date) {
        return date == null ? null : date.toInstant().toString();
    }

    private static WebApplicationException unknownExecution(long executionId) {
        return error(404, "No job execution with ID " + executionId);
    }

    private static WebApplicationException error(int status, String message) {
        return new WebApplicationException(Response.status(status)
            .type(MediaType.APPLICATION_JSON).entity(Map.of("error", message)).build());
    }
}
