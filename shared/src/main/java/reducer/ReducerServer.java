package reducer;

import dto.Store;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

public class ReducerServer {

    static final Logger logger = Logger.getLogger(ReducerServer.class.getName());
    private final int port;
    private ServerSocket serverSocket;
    private volatile boolean running = true;

    private final Map<String, ReduceTask> activeReduceTasks = new HashMap<>();
    private final List<Thread> clientHandlerThreads = new ArrayList<>();
    private static final long TASK_COMPLETION_TIMEOUT_MS = 30000;

    public ReducerServer(int port) {
        this.port = port;
    }

    public void startServer() {
        try {
            serverSocket = new ServerSocket(port);
            logger.info("ReducerServer started on port: " + port);
            while (running) {
                try {
                    Socket clientSocket = serverSocket.accept();
                    logger.info("Reducer: Connection received from: " + clientSocket.getInetAddress());
                    ReducerClientHandler handler = new ReducerClientHandler(clientSocket, this);
                    Thread handlerThread = new Thread(handler);
                    synchronized (clientHandlerThreads) {
                        clientHandlerThreads.add(handlerThread);
                    }
                    handlerThread.start();
                    synchronized (clientHandlerThreads) {
                         clientHandlerThreads.removeIf(t -> !t.isAlive());
                    }
                } catch (IOException e) {
                    if (!running) {
                         logger.info("ReducerServer socket closed, stopping accept loop.");
                         break;
                    }
                    logger.log(Level.SEVERE, "Reducer: Error accepting client connection", e);
                }
            }
        } catch (IOException e) {
            if (running) {
                logger.log(Level.SEVERE, "Reducer: Could not start on port " + port, e);
            }
        } finally {
            if (!running) {
                logger.info("ReducerServer accept loop finished due to shutdown signal.");
            }
            closeServerResources();
        }
    }

    public void stopServer() {
        logger.info("ReducerServer shutting down...");
        running = false;
        closeServerResources();
        logger.info("Interrupting active ReducerClientHandler threads...");
        synchronized (clientHandlerThreads) {
            for (Thread t : clientHandlerThreads) {
                if (t.isAlive()) {
                    t.interrupt();
                }
            }
            clientHandlerThreads.clear();
        }
        logger.info("ReducerServer shutdown signal sent.");
    }

    private void closeServerResources() {
         try {
            if (serverSocket != null && !serverSocket.isClosed()) {
                serverSocket.close();
                logger.info("ReducerServer socket closed.");
            }
        } catch (IOException e) {
            logger.log(Level.SEVERE, "Reducer: Error closing server socket", e);
        }
    }

    public String initializeReduceTask(int expectedWorkers) {
        String taskId = UUID.randomUUID().toString();
        ReduceTask task = new ReduceTask(taskId, expectedWorkers, TASK_COMPLETION_TIMEOUT_MS);
        synchronized (activeReduceTasks) {
            activeReduceTasks.put(taskId, task);
        }
        logger.info("Reducer: Initialized task " + taskId + ", expecting " + expectedWorkers + " workers.");
        return taskId;
    }

    public void submitDataToTask(String taskId, List<Store> workerResults) {
        ReduceTask task;
        synchronized (activeReduceTasks) {
             task = activeReduceTasks.get(taskId);
        }
        if (task != null) {
            task.addWorkerResults(workerResults);
             logger.fine("Reducer: Received data for task " + taskId + ". " + workerResults.size() + " stores.");
        } else {
            logger.warning("Reducer: Data for unknown/completed/timed-out task ID: " + taskId);
        }
    }

    public Object getTaskResults(String taskId) {
        ReduceTask task;
        synchronized (activeReduceTasks) {
            task = activeReduceTasks.get(taskId);
        }

        if (task == null) {
            logger.warning("Reducer: Get results requested for unknown/completed/timed-out task ID: " + taskId);
            return "TASK_NOT_FOUND_OR_NOT_COMPLETE";
        }

        try {
            List<Store> results = task.getAggregatedResultsBlocking();
            if (task.isTimedOutCompletely()) {
                logger.warning("Reducer: Task " + taskId + " timed out. Returning collected: " + (results != null ? results.size() : "0") + " stores.");
                 synchronized (activeReduceTasks) {
                    activeReduceTasks.remove(taskId);
                 }
                 return results != null ? results : new ArrayList<Store>();
            }

            if (results != null) {
                logger.info("Reducer: Returning " + results.size() + " results for task " + taskId + ". Workers reported: " + task.getWorkersReceivedCount() + "/" + task.getExpectedWorkers());
                 synchronized (activeReduceTasks) {
                    activeReduceTasks.remove(taskId);
                 }
                return results;
            } else {
                logger.warning("Reducer: Task " + taskId + " finished waiting but results are unexpectedly null.");
                synchronized(activeReduceTasks){
                    activeReduceTasks.remove(taskId);
                }
                return "TASK_UNKNOWN_STATE";
            }
        } catch (InterruptedException e) {
            logger.warning("Reducer: Get task results interrupted for task " + taskId);
            Thread.currentThread().interrupt();
            return "TASK_INTERRUPTED";
        } finally {
             synchronized (activeReduceTasks) {
                ReduceTask lingeringTask = activeReduceTasks.get(taskId);
                 if (lingeringTask != null && System.currentTimeMillis() > lingeringTask.getTaskCreationTime() + lingeringTask.getTaskTimeoutMs() + 60000) {
                     logger.warning("Reducer: Forcefully removing lingering task " + taskId);
                     activeReduceTasks.remove(taskId);
                 }
             }
        }
    }

    public static void main(String[] args) {
        int port = 7001;
        if (args.length > 0) {
            try {
                port = Integer.parseInt(args[0]);
            } catch (NumberFormatException e) {
                logger.severe("Invalid port: " + args[0] + ". Using default " + port);
            }
        }
        ReducerServer reducer = new ReducerServer(port);
        Runtime.getRuntime().addShutdownHook(new Thread(reducer::stopServer));
        reducer.startServer();
        logger.info("ReducerServer main method finished.");
    }
}

class ReducerClientHandler implements Runnable {
    private static final Logger logger = Logger.getLogger(ReducerClientHandler.class.getName());
    private final Socket clientSocket;
    private final ReducerServer reducerServer;

    public ReducerClientHandler(Socket socket, ReducerServer server) {
        this.clientSocket = socket;
        this.reducerServer = server;
    }

    @Override
    public void run() {
        ObjectInputStream ois = null;
        ObjectOutputStream oos = null;
        try {
            ois = new ObjectInputStream(clientSocket.getInputStream());
            oos = new ObjectOutputStream(clientSocket.getOutputStream());

             if (Thread.currentThread().isInterrupted()) {
                logger.info("Reducer Handler: Thread interrupted before reading request from " + clientSocket.getInetAddress());
                return;
             }

            String requestType = (String) ois.readObject();
            logger.fine("Reducer Handler: Request " + requestType + " from " + clientSocket.getInetAddress());

             if (Thread.currentThread().isInterrupted()) {
                 logger.info("Reducer Handler: Thread interrupted after reading request type from " + clientSocket.getInetAddress());
                 return;
             }

            switch (requestType) {
                case "INITIALIZE_REDUCE_TASK":
                    int expectedWorkers = ois.readInt();
                    String taskIdInit = reducerServer.initializeReduceTask(expectedWorkers);
                    oos.writeObject(taskIdInit);
                    break;
                case "SUBMIT_WORKER_DATA":
                    String taskIdSubmit = (String) ois.readObject();
                    @SuppressWarnings("unchecked")
                    List<Store> workerResults = (List<Store>) ois.readObject();
                    reducerServer.submitDataToTask(taskIdSubmit, workerResults);
                    oos.writeObject("ACK_DATA_RECEIVED");
                    break;
                case "GET_REDUCE_RESULT":
                    String taskIdGet = (String) ois.readObject();
                    Object results = reducerServer.getTaskResults(taskIdGet);
                    oos.writeObject(results);
                    break;
                default:
                    logger.warning("Reducer Handler: Unknown request type: " + requestType);
                    oos.writeObject("ERROR_UNKNOWN_REQUEST_TYPE");
                    break;
            }
            oos.flush();

        } catch (SocketTimeoutException e){
            logger.log(Level.WARNING, "Reducer Handler: Socket timeout for " + clientSocket.getInetAddress());
        } catch (IOException | ClassNotFoundException e) {
             if (Thread.currentThread().isInterrupted()) {
                logger.info("Reducer Handler: I/O or ClassNotFound exception likely due to interrupt for " + clientSocket.getInetAddress());
             } else if (e instanceof java.net.SocketException && (e.getMessage().contains("Socket closed") || e.getMessage().contains("Connection reset"))) {
                 logger.info("Reducer Handler: Socket closed or reset for " + clientSocket.getInetAddress() + ", likely due to client/server shutdown or interrupt.");
             } else {
                logger.log(Level.SEVERE, "Reducer Handler: Error for " + clientSocket.getInetAddress() + ": " + e.getMessage(), e);
             }
        } finally {
            try {
                if (oos != null) oos.close();
                if (ois != null) ois.close();
                if (clientSocket != null && !clientSocket.isClosed()) clientSocket.close();
            } catch (IOException e) {
                logger.log(Level.WARNING, "Reducer Handler: Error closing resources for " + clientSocket.getInetAddress(), e);
            }
             logger.fine("Reducer Handler finished for " + clientSocket.getInetAddress());
        }
    }
}

class ReduceTask {
    private final String taskId;
    final int expectedWorkers;
    private final List<Store> aggregatedResults = new ArrayList<>();
    private int workersReceivedCount;
    private final Object lock = new Object();
    final long taskCreationTime;
    final long taskTimeoutMs;
    private boolean timedOutCompletely = false;

    public ReduceTask(String taskId, int expectedWorkers, long taskTimeoutMs) {
        this.taskId = taskId;
        this.expectedWorkers = expectedWorkers;
        this.workersReceivedCount = 0;
        this.taskCreationTime = System.currentTimeMillis();
        this.taskTimeoutMs = taskTimeoutMs;
    }

    public String getTaskId() { return taskId; }
    public long getTaskCreationTime() { return taskCreationTime; }
    public long getTaskTimeoutMs() { return taskTimeoutMs; }
    public int getExpectedWorkers() { return expectedWorkers; }
    public boolean isTimedOutCompletely() { return timedOutCompletely; }

    public int getWorkersReceivedCount() {
         synchronized(lock) {
              return workersReceivedCount;
         }
    }

    public void addWorkerResults(List<Store> results) {
        if (System.currentTimeMillis() > taskCreationTime + taskTimeoutMs) {
            timedOutCompletely = true;
            ReducerServer.logger.warning("Task " + taskId + ": Data received after task timeout. Discarding.");
            synchronized(lock){
                lock.notifyAll();
            }
            return;
        }
        synchronized (lock) {
             if (timedOutCompletely || System.currentTimeMillis() > taskCreationTime + taskTimeoutMs) {
                timedOutCompletely = true;
                lock.notifyAll();
                return;
             }
            if (results != null) {
                this.aggregatedResults.addAll(results);
            }
            this.workersReceivedCount++;
            ReducerServer.logger.finest("Task "+ taskId + ": Worker "+ workersReceivedCount + "/" + expectedWorkers + " reported.");
            if (this.workersReceivedCount >= this.expectedWorkers) {
                lock.notifyAll();
            }
        }
    }

    public List<Store> getAggregatedResultsBlocking() throws InterruptedException {
        synchronized (lock) {
            long deadLine = taskCreationTime + taskTimeoutMs;
            long timeLeft = deadLine - System.currentTimeMillis();

            while (workersReceivedCount < expectedWorkers && timeLeft > 0 && !timedOutCompletely) {
                lock.wait(timeLeft);
                 if (Thread.currentThread().isInterrupted()) {
                     throw new InterruptedException("Waiting for reduce task completion was interrupted.");
                 }
                 if (System.currentTimeMillis() >= deadLine) {
                     timedOutCompletely = true;
                 }
                 timeLeft = deadLine - System.currentTimeMillis();
            }

            if (workersReceivedCount < expectedWorkers && timeLeft <= 0) {
                 ReducerServer.logger.warning("Task " + taskId + " timed out waiting for all workers. Expected: " + expectedWorkers + ", Received: " + workersReceivedCount);
                 timedOutCompletely = true;
            }
            return new ArrayList<>(this.aggregatedResults);
        }
    }
}