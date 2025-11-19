package master;

public class WorkerInfo {
    private final int id;
    private final String host;
    private final int port;

    public WorkerInfo(int id, String host, int port) {
        this.id = id;
        this.host = host;
        this.port = port;
    }

    public int getId() {
        return id;
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    @Override
    public String toString() {
        return "WorkerInfo{id=" + id + ", host='" + host + "', port=" + port + '}';
    }
}