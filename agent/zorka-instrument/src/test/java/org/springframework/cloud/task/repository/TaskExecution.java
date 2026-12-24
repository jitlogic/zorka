package org.springframework.cloud.task.repository;

/** Fake of Spring Cloud Task's execution, with fields of any type. */
public class TaskExecution {

    private final Object executionId;
    private final Object exitCode;
    private final Object taskName;
    private final Object startTime;
    private final Object endTime;

    public TaskExecution(Object executionId, Object exitCode, Object taskName, Object startTime, Object endTime) {
        this.executionId = executionId;
        this.exitCode = exitCode;
        this.taskName = taskName;
        this.startTime = startTime;
        this.endTime = endTime;
    }

    public Object getExecutionId() {
        return executionId;
    }

    public Object getExitCode() {
        return exitCode;
    }

    public Object getTaskName() {
        return taskName;
    }

    public Object getStartTime() {
        return startTime;
    }

    public Object getEndTime() {
        return endTime;
    }
}
