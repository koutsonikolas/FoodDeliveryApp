package master;

import java.io.*;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;


public class Master {

    private static final Logger logger = Logger.getLogger(Master.class.getName());
    private final int port;
    private final List<WorkerInfo> workers = Collections.synchronizedList(new ArrayList<>());
    private ServerSocket serverSocket;
    private volatile boolean running = true;

    private final List<Thread> clientHandlerThreads = Collections.synchronizedList(new ArrayList<>());

    private final String reducerHost;
    private final int reducerPort;

    public Master(int port, String workerConfigPath, String reducerHost, int reducerPort) {
        this.port = port;
        this.reducerHost = reducerHost;
        this.reducerPort = reducerPort;
        loadWorkerConfiguration(workerConfigPath);
    }

    public String getReducerHost() {
        return reducerHost;
    }

    public int getReducerPort() {
        return reducerPort;
    }

    private void loadWorkerConfiguration(String configPath) {
        logger.info("Loading worker configuration from: " + configPath);
        try (BufferedReader reader = new BufferedReader(new FileReader(configPath))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                String[] parts = line.split(",");
                if (parts.length == 3) {
                    try {
                        int id = Integer.parseInt(parts[0].trim());
                        String host = parts[1].trim();
                        int workerPort = Integer.parseInt(parts[2].trim());
                        WorkerInfo info = new WorkerInfo(id, host, workerPort);
                        workers.add(info);
                        logger.info("Loaded worker: " + info);
                    } catch (NumberFormatException e) {
                        logger.warning("Skipping invalid line in config: " + line + " - " + e.getMessage());
                    }
                } else {
                     logger.warning("Skipping malformed line in config: " + line);
                }
            }
            workers.sort((w1, w2) -> Integer.compare(w1.getId(), w2.getId()));

        } catch (IOException e) {
            logger.log(Level.SEVERE, "Failed to load worker configuration: " + configPath, e);
            throw new RuntimeException("Worker configuration loading failed.", e);
        }
        if (workers.isEmpty()) {
            logger.severe("No workers loaded! Master cannot function properly.");
             throw new RuntimeException("No workers configured.");
        }
         logger.info("Total workers loaded: " + workers.size());
    }


    public void startServer() {
        try {
            serverSocket = new ServerSocket(port);
            logger.info("Master server started on port: " + port);
            running = true;

            while (running) {
                try {
                    Socket clientSocket = serverSocket.accept();
                    logger.info("Client connected: " + clientSocket.getInetAddress());

                    ClientHandler clientHandlerRunnable = new ClientHandler(clientSocket, this, reducerHost, reducerPort);
                    Thread clientThread = new Thread(clientHandlerRunnable);
                    clientThread.setName("ClientHandler-" + clientSocket.getInetAddress());
                    clientHandlerThreads.add(clientThread);
                    clientThread.start();

                    clientHandlerThreads.removeIf(t -> !t.isAlive());

                } catch (IOException e) {
                    if (!running || serverSocket.isClosed()) {
                        logger.info("Server socket closed or shutting down, stopping accept loop.");
                        break;
                    }
                    logger.log(Level.SEVERE, "Error accepting client connection", e);
                }
            }
        } catch (IOException e) {
            if (running) {
                logger.log(Level.SEVERE, "Could not start server on port " + port, e);
            }
        } finally {
             if (!running) {
                  logger.info("Accept loop finished due to shutdown signal.");
             }
              closeServerSocket();
        }
    }

    public void stopServer() {
        logger.info("Shutting down Master server...");
        running = false;

        closeServerSocket();

        logger.info("Interrupting active client handler threads...");
        synchronized (clientHandlerThreads) {
            for (Thread t : clientHandlerThreads) {
                if (t.isAlive()) {
                    t.interrupt();
                }
            }
        }
         logger.info("Master server shut down signal sent.");
    }

    private void closeServerSocket() {
        if (serverSocket != null && !serverSocket.isClosed()) {
            try {
                serverSocket.close();
                logger.info("Server socket closed.");
            } catch (IOException e) {
                logger.log(Level.SEVERE, "Error closing server socket", e);
            }
        }
    }

    public List<WorkerInfo> getWorkers() {
        return Collections.unmodifiableList(workers);
    }

    public WorkerInfo getWorkerForStore(String storeName) {
        if (workers.isEmpty()) {
            return null;
        }
        int hashCode = storeName.hashCode();
        int positiveHashCode = hashCode == Integer.MIN_VALUE ? 0 : Math.abs(hashCode);
        int workerIndex = positiveHashCode % workers.size();
        return workers.get(workerIndex);
    }

    public static void main(String[] args) {
        if (args.length < 4) {
            System.err.println("Usage: java master.Master <master_port> <worker_config_file_path> <reducer_host> <reducer_port>");
            System.exit(1);
        }

        try {
            int masterPort = Integer.parseInt(args[0]);
            String configPath = args[1];
            String reducerHostArg = args[2];
            int reducerPortArg = Integer.parseInt(args[3]);

            Master master = new Master(masterPort, configPath, reducerHostArg, reducerPortArg);

            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                 logger.info("Shutdown hook triggered. Stopping server...");
                 master.stopServer();
                 logger.info("Shutdown hook finished.");
             }));

            master.startServer();

        } catch (NumberFormatException e) {
            System.err.println("Invalid port number for master or reducer: " + e.getMessage());
            System.exit(1);
        } catch (RuntimeException e) {
             System.err.println("Failed to initialize Master: " + e.getMessage());
            e.printStackTrace();
             System.exit(1);
        }
        logger.info("Master process finishing.");
    }
}