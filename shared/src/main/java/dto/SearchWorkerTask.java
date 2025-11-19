package dto;

import java.io.Serializable;

public class SearchWorkerTask implements Serializable {
    private static final long serialVersionUID = 20L;

    private final FilterCriteria filterCriteria;
    private final String reducerHost;
    private final int reducerPort;
    private final String taskId;

    public SearchWorkerTask(FilterCriteria filterCriteria, String reducerHost, int reducerPort, String taskId) {
        this.filterCriteria = filterCriteria;
        this.reducerHost = reducerHost;
        this.reducerPort = reducerPort;
        this.taskId = taskId;
    }

    public FilterCriteria getFilterCriteria() { return filterCriteria; }
    public String getReducerHost() { return reducerHost; }
    public int getReducerPort() { return reducerPort; }
    public String getTaskId() { return taskId; }

    @Override
    public String toString() {
        return "SearchWorkerTask{" +
               "filterCriteria=" + filterCriteria +
               ", reducerHost='" + reducerHost + '\'' +
               ", reducerPort=" + reducerPort +
               ", taskId='" + taskId + '\'' +
               '}';
    }
}