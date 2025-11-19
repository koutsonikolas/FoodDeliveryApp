package master;

import dto.*;
import java.io.*;
import java.net.Socket;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

public class ClientHandler implements Runnable {

    private static final Logger logger = Logger.getLogger(ClientHandler.class.getName());
    private final Socket clientSocket;
    private final Master master;
    private ObjectOutputStream out;
    private ObjectInputStream in;

    private final String reducerHost;
    private final int reducerPort;
    private static final long GET_REDUCER_RESULT_TIMEOUT_MS = 45000;
    private static final long WORKER_DISPATCH_JOIN_TIMEOUT_MS = 10000;
    private static final long WORKER_AGGREGATION_JOIN_TIMEOUT_MS = 20000;

    public ClientHandler(Socket socket, Master master, String reducerHost, int reducerPort) {
        this.clientSocket = socket;
        this.master = master;
        this.reducerHost = reducerHost;
        this.reducerPort = reducerPort;
    }

    @Override
    public void run() {
        try {
            out = new ObjectOutputStream(clientSocket.getOutputStream());
            in = new ObjectInputStream(clientSocket.getInputStream());
            logger.info("ClientHandler started for " + clientSocket.getInetAddress());

            Object requestObject;
            while (!Thread.currentThread().isInterrupted() && (requestObject = in.readObject()) != null) {
                logger.fine("Received object from client: " + requestObject.getClass().getName());
                if (requestObject instanceof Store) {
                    Store storeToAdd = (Store) requestObject;
                    logger.info("Received ADD_STORE request for: " + storeToAdd.getStoreName());
                    handleStoreUpdateRequest(storeToAdd, RequestType.ADD_STORE);
                } else if (requestObject instanceof FilterCriteria) {
                    FilterCriteria criteria = (FilterCriteria) requestObject;
                    logger.info("Received SEARCH_STORES request with criteria: " + criteria);
                    handleSearchRequest(criteria);
                } else if (requestObject instanceof PurchaseRequest) {
                    PurchaseRequest purchase = (PurchaseRequest) requestObject;
                    logger.info("Received PURCHASE_PRODUCTS request: " + purchase);
                    handlePurchaseRequest(purchase);
                } else if (requestObject instanceof AddProductRequest) {
                    AddProductRequest req = (AddProductRequest) requestObject;
                    logger.info("Received ADD_PRODUCT request for store: " + req.getStoreName());
                    forwardUpdateRequestToWorker(req.getStoreName(), RequestType.ADD_PRODUCT, req);
                } else if (requestObject instanceof UpdateStockRequest) {
                    UpdateStockRequest req = (UpdateStockRequest) requestObject;
                    logger.info("Received UPDATE_STOCK request for store: " + req.getStoreName() + ", product: " + req.getProductName());
                    forwardUpdateRequestToWorker(req.getStoreName(), RequestType.UPDATE_STOCK, req);
                } else if (requestObject instanceof RateStoreRequest) {
                    RateStoreRequest req = (RateStoreRequest) requestObject;
                    logger.info("Received RATE_STORE request for store: " + req.getStoreName() + " with rating: " + req.getRating());
                    forwardUpdateRequestToWorker(req.getStoreName(), RequestType.RATE_STORE, req);
                }
                else if (requestObject instanceof RemoveProductRequest) {
                    RemoveProductRequest req = (RemoveProductRequest) requestObject;
                    logger.info("Received REMOVE_PRODUCT request for store: " + req.getStoreName() + ", product: " + req.getProductName());
                    forwardUpdateRequestToWorker(req.getStoreName(), RequestType.REMOVE_PRODUCT, req);
                }
                else if (requestObject instanceof GetStoreProductSalesRequest) {
                    GetStoreProductSalesRequest req = (GetStoreProductSalesRequest) requestObject;
                    logger.info("Received GET_STORE_PRODUCT_SALES request for store: " + req.getStoreName());
                    forwardUpdateRequestToWorker(req.getStoreName(), RequestType.GET_STORE_PRODUCT_SALES, req);
                }
                else if (requestObject instanceof RequestType) {
                    RequestType reqType = (RequestType) requestObject;
                    if (reqType == RequestType.GET_AGGREGATED_SALES_BY_FOOD_CATEGORY) {
                        logger.info("Received GET_AGGREGATED_SALES_BY_FOOD_CATEGORY request.");
                        handleGetAggregatedSales(RequestType.GET_AGGREGATED_SALES_BY_FOOD_CATEGORY);
                    } else if (reqType == RequestType.GET_AGGREGATED_SALES_BY_PRODUCT_CATEGORY) {
                        logger.info("Received GET_AGGREGATED_SALES_BY_PRODUCT_CATEGORY request.");
                        handleGetAggregatedSales(RequestType.GET_AGGREGATED_SALES_BY_PRODUCT_CATEGORY);
                    } else {
                        logger.warning("Received unknown direct RequestType: " + reqType);
                        sendResponse(new Response(Response.Status.FAILED, "Unknown direct request type received by master.", null));
                    }
                }
                else {
                    logger.warning("Received unknown object type: " + requestObject.getClass().getName() + " with value: " + requestObject.toString());
                    sendResponse(new Response(Response.Status.FAILED, "Unknown request type", null));
                }
            }
        } catch (EOFException e) {
            logger.info("Client " + clientSocket.getInetAddress() + " closed connection (EOF).");
        } catch (SocketException e){
            if (!Thread.currentThread().isInterrupted()) {
                logger.log(Level.INFO, "SocketException for client " + clientSocket.getInetAddress() + " (e.g. connection reset, broken pipe): " + e.getMessage());
            } else {
                logger.info("ClientHandler interrupted, SocketException during read/write likely due to shutdown for " + clientSocket.getInetAddress());
            }
        } catch (IOException | ClassNotFoundException e) {
            if (!Thread.currentThread().isInterrupted()) { logger.log(Level.SEVERE, "Error handling client " + clientSocket.getInetAddress(), e); } else { logger.info("ClientHandler interrupted, likely during shutdown."); }
        } catch (Throwable t) { // Πιάσε οποιοδήποτε Throwable για να μην "πεθάνει" το νήμα αθόρυβα
            logger.log(Level.SEVERE, "CRITICAL UNHANDLED ERROR in ClientHandler for " + clientSocket.getInetAddress() + ": " + t.getMessage(), t);
            // Προσπάθησε να στείλεις ένα γενικό σφάλμα στον client αν η σύνδεση είναι ακόμα ζωντανή
            if (out != null && !clientSocket.isClosed() && !clientSocket.isOutputShutdown()) {
                try {
                    sendResponse(new Response(Response.Status.FAILED, "Critical server error occurred.", null));
                } catch (Exception ex) {
                    logger.log(Level.SEVERE, "Failed to send critical error response to client.", ex);
                }
            }
        }
        finally {
            logger.info("ClientHandler for " + clientSocket.getInetAddress() + " is finishing. Closing connection.");
            closeConnection();
        }
    }

    private void forwardUpdateRequestToWorker(String storeName, RequestType type, Serializable requestData) {
        WorkerInfo targetWorker = master.getWorkerForStore(storeName);
        if (targetWorker == null) {
            logger.severe("No worker found for store: " + storeName + " (update request type: " + type + ")");
            sendResponse(new Response(Response.Status.FAILED, "Internal Server Error: Store's worker not found.", null));
            return;
        }
        logger.info("Forwarding " + type + " for " + storeName + " to Worker " + targetWorker.getId());
        try (Socket workerSocket = new Socket(targetWorker.getHost(), targetWorker.getPort());
             ObjectOutputStream workerOut = new ObjectOutputStream(workerSocket.getOutputStream());
             ObjectInputStream workerIn = new ObjectInputStream(workerSocket.getInputStream()))
        {
            workerOut.writeObject(type);
            workerOut.writeObject(requestData);
            workerOut.flush();
            Response workerResponse = (Response) workerIn.readObject();
            logger.info("Received response from Worker " + targetWorker.getId() + " for " + type + ": " + workerResponse);
            sendResponse(workerResponse);
        } catch (IOException | ClassNotFoundException e) {
            logger.log(Level.SEVERE, "Failed communication with Worker " + targetWorker.getId() + " for update on " + storeName + " for type " + type, e);
            sendResponse(new Response(Response.Status.FAILED, "Error communicating with storage node for update (" + type +")", null));
        } catch (Exception e) {
            logger.log(Level.SEVERE, "Unexpected error during forwardUpdateRequestToWorker for " + storeName + ", type " + type, e);
            sendResponse(new Response(Response.Status.FAILED, "Unexpected server error during update (" + type + ")", null));
        }
    }

    private void handleStoreUpdateRequest(Store storeData, RequestType type) {
        // ... (ο κώδικας παραμένει ίδιος)
        storeData.calculateAndSetPriceCategory();
        logger.info("Calculated price category for " + storeData.getStoreName() + ": " + storeData.getPriceCategory());
        WorkerInfo targetWorker = master.getWorkerForStore(storeData.getStoreName());
        if (targetWorker == null) {
            logger.severe("No worker found for store: " + storeData.getStoreName() + " (store update/add request)");
            sendResponse(new Response(Response.Status.FAILED, "Internal Server Error: Store's worker not found for assignment.", null));
            return;
        }
        logger.info("Assigning/Updating store " + storeData.getStoreName() + " on Worker " + targetWorker.getId());
        try (Socket workerSocket = new Socket(targetWorker.getHost(), targetWorker.getPort());
             ObjectOutputStream workerOut = new ObjectOutputStream(workerSocket.getOutputStream());
             ObjectInputStream workerIn = new ObjectInputStream(workerSocket.getInputStream()))
        {
            workerOut.writeObject(type); // ADD_STORE
            workerOut.writeObject(storeData);
            workerOut.flush();
            Response workerResponse = (Response) workerIn.readObject();
            logger.info("Received response from Worker " + targetWorker.getId() + ": " + workerResponse);
            sendResponse(workerResponse);
        } catch (IOException | ClassNotFoundException e) {
            logger.log(Level.SEVERE, "Failed communication with Worker " + targetWorker.getId() + " for store " + storeData.getStoreName(), e);
            sendResponse(new Response(Response.Status.FAILED, "Error communicating with storage node for store setup", null));
        }
    }

    private void handleSearchRequest(FilterCriteria criteria) {
        // ... (ο κώδικας παραμένει ίδιος, όπως τον ελέγξαμε προηγουμένως)
        List<WorkerInfo> workers = master.getWorkers();
        if (workers.isEmpty()) {
            sendResponse(new Response(Response.Status.FAILED, "No workers available for search", null));
            return;
        }
        int expectedWorkers = workers.size();
        String initialTaskId = null;

        try {
            initialTaskId = initializeTaskOnReducer(expectedWorkers);
            if (initialTaskId == null) {
                sendResponse(new Response(Response.Status.FAILED, "Failed to initialize task on Reducer.", null));
                return;
            }
            logger.info("Search task initialized on Reducer. Task ID: " + initialTaskId);
        } catch (IOException | ClassNotFoundException e) {
            logger.log(Level.SEVERE, "Failed to communicate with Reducer to initialize search task", e);
            sendResponse(new Response(Response.Status.FAILED, "Error initializing search on Reducer.", null));
            return;
        }

        final String taskId = initialTaskId;
        final int[] workersAcknowledged = {0};
        List<Thread> workerDispatchThreads = new ArrayList<>();

        for (WorkerInfo worker : workers) {
            SearchWorkerTask taskForWorker = new SearchWorkerTask(criteria, this.reducerHost, this.reducerPort, taskId);
            Runnable dispatchRunnable = () -> {
                try (Socket workerSocket = new Socket(worker.getHost(), worker.getPort());
                     ObjectOutputStream workerOut = new ObjectOutputStream(workerSocket.getOutputStream());
                     ObjectInputStream workerIn = new ObjectInputStream(workerSocket.getInputStream())) {

                    workerOut.writeObject(RequestType.SEARCH_STORES);
                    workerOut.writeObject(taskForWorker);
                    workerOut.flush();
                    logger.info("Sent search task " + taskId + " to Worker " + worker.getId());

                    String workerResponse = (String) workerIn.readObject();
                    if ("ACK_SEARCH_TASK_RECEIVED".equals(workerResponse)) {
                        logger.info("Worker " + worker.getId() + " acknowledged search task " + taskId);
                        synchronized (workersAcknowledged) {
                            workersAcknowledged[0]++;
                        }
                    } else {
                        logger.warning("Worker " + worker.getId() + " sent unexpected ACK for search task " + taskId + ": " + workerResponse);
                    }
                } catch (IOException | ClassNotFoundException e) {
                    logger.log(Level.SEVERE, "Failed communication with Worker " + worker.getId() + " for search task " + taskId, e);
                } catch (Exception e) { // Πιάσε και άλλα πιθανά RuntimeExceptions εδώ
                    logger.log(Level.SEVERE, "Unexpected error in worker dispatch thread for Worker " + worker.getId() + ", task " + taskId, e);
                }
            };
            Thread t = new Thread(dispatchRunnable);
            t.setName("DispatchToWorker-" + worker.getId() + "-Task-" + taskId.substring(0, Math.min(8, taskId.length())));
            workerDispatchThreads.add(t);
            t.start();
        }

        for (Thread t : workerDispatchThreads) {
            try {
                t.join(WORKER_DISPATCH_JOIN_TIMEOUT_MS);
            } catch (InterruptedException e) {
                logger.warning("Interrupted while waiting for worker dispatch threads for task " + taskId);
                Thread.currentThread().interrupt();
            }
        }
        logger.info(workersAcknowledged[0] + "/" + expectedWorkers + " workers acknowledged search task " + taskId + ". Now getting results from Reducer.");

        try {
            logger.info("Requesting final results from Reducer for search task: " + taskId);
            List<Store> finalResults = getResultsFromReducer(taskId);

            if (finalResults != null) {
                logger.info("Received " + finalResults.size() + " stores from Reducer for task " + taskId);
                sendResponse(new Response(Response.Status.SUCCESS, "Search complete.", new ArrayList<>(finalResults)));
            } else {
                logger.warning("Failed to get results from Reducer for task " + taskId + " (Reducer might have timed out or task not found).");
                sendResponse(new Response(Response.Status.FAILED, "Failed to retrieve results from Reducer or search timed out.", new ArrayList<Store>())); // Στείλε κενή λίστα
            }
        } catch (IOException | ClassNotFoundException e) {
            logger.log(Level.SEVERE, "Error getting results from Reducer for task " + taskId, e);
            sendResponse(new Response(Response.Status.FAILED, "Error communicating with Reducer for results.", new ArrayList<Store>())); // Στείλε κενή λίστα
        } catch (Exception e) {
            logger.log(Level.SEVERE, "Unexpected error while getting results from Reducer for task " + taskId, e);
            sendResponse(new Response(Response.Status.FAILED, "Unexpected server error while fetching search results.", new ArrayList<Store>())); // Στείλε κενή λίστα
        }
    }

    private void handleGetAggregatedSales(RequestType aggregationRequestType) {
        logger.info("Master: Starting aggregation task " + aggregationRequestType);
        List<WorkerInfo> workers = master.getWorkers();
        if (workers.isEmpty()) {
            logger.warning("Master: No workers available for aggregation " + aggregationRequestType);
            sendResponse(new Response(Response.Status.FAILED, "No workers available for aggregation.", null));
            return;
        }

        Map<String, Double> finalAggregatedSales = new HashMap<>();
        List<Thread> workerThreads = new ArrayList<>();
        List<Map<String, Double>> partialResultsList = Collections.synchronizedList(new ArrayList<>());

        logger.info("Master: Dispatching " + aggregationRequestType + " to " + workers.size() + " workers.");

        for (WorkerInfo worker : workers) {
            Runnable task = () -> {
                String threadName = Thread.currentThread().getName();
                logger.fine("Master: Aggregation thread " + threadName + " for Worker " + worker.getId() + " starting for " + aggregationRequestType);
                try (Socket workerSocket = new Socket(worker.getHost(), worker.getPort());
                     ObjectOutputStream workerOut = new ObjectOutputStream(workerSocket.getOutputStream());
                     ObjectInputStream workerIn = new ObjectInputStream(workerSocket.getInputStream())) {

                    workerOut.writeObject(aggregationRequestType);
                    workerOut.flush();
                    logger.fine("Master: Sent " + aggregationRequestType + " to Worker " + worker.getId() + " from thread " + threadName);

                    Object responseObject = workerIn.readObject();
                    if (responseObject instanceof Response) {
                        Response workerResponse = (Response) responseObject;
                        if (workerResponse.getStatus() == Response.Status.SUCCESS && workerResponse.getData() instanceof Map) {
                            @SuppressWarnings("unchecked")
                            Map<String, Double> workerPartialSales = (Map<String, Double>) workerResponse.getData();
                            partialResultsList.add(workerPartialSales);
                            logger.info("Master: Received partial aggregation from Worker " + worker.getId() + " (Thread " + threadName + "). Data size: " + workerPartialSales.size());
                        } else {
                            logger.warning("Worker " + worker.getId() + " (Thread " + threadName + ") failed for " + aggregationRequestType + " or sent invalid data. Status: " + workerResponse.getStatus() + ", Data type: " + (workerResponse.getData() != null ? workerResponse.getData().getClass().getName() : "null"));
                        }
                    } else {
                        logger.warning("Worker " + worker.getId() + " (Thread " + threadName + ") sent unexpected object type: " + (responseObject != null ? responseObject.getClass().getName() : "null"));
                    }
                } catch (IOException | ClassNotFoundException e) {
                    logger.log(Level.SEVERE, "Master: Failed communication with Worker " + worker.getId() + " (Thread " + threadName + ") for aggregation " + aggregationRequestType, e);
                } catch (Exception e) { // Πιάσε και άλλα RuntimeExceptions μέσα στο thread του worker
                    logger.log(Level.SEVERE, "Master: Unexpected error in aggregation thread for Worker " + worker.getId() + " (Thread " + threadName + ") for " + aggregationRequestType, e);
                }
                logger.fine("Master: Aggregation thread " + threadName + " for Worker " + worker.getId() + " finishing.");
            };
            Thread t = new Thread(task);
            t.setName("AggregationWorker-" + worker.getId() + "-" + aggregationRequestType.name().substring(Math.min(20, aggregationRequestType.name().length()))); // Πιο σύντομο όνομα
            workerThreads.add(t);
            t.start();
        }

        int completedWorkers = 0;
        for (Thread t : workerThreads) {
            try {
                t.join(WORKER_AGGREGATION_JOIN_TIMEOUT_MS);
                if (!t.isAlive()) {
                    completedWorkers++;
                } else {
                    logger.warning("Master: Worker thread " + t.getName() + " for aggregation timed out and is still alive. Interrupting.");
                    t.interrupt(); // Προσπάθησε να τον διακόψεις αν δεν τελείωσε
                }
            } catch (InterruptedException e) {
                logger.warning("Master: Interrupted while waiting for worker aggregation thread " + t.getName());
                Thread.currentThread().interrupt();
            }
        }
        logger.info("Master: Aggregation threads processing completed. " + completedWorkers + "/" + workers.size() + " workers reported/finished. Collected " + partialResultsList.size() + " partial result sets.");

        try { // Πρόσθεσε try-catch γύρω από τη λογική του reduce
            double grandTotal = 0.0;
            synchronized (partialResultsList) {
                for (Map<String, Double> partialMap : partialResultsList) {
                    if (partialMap == null) continue; // Έλεγχος για null map
                    for (Map.Entry<String, Double> entry : partialMap.entrySet()) {
                        String key = entry.getKey();
                        Double value = entry.getValue();
                        if (key == null || value == null) { // Έλεγχος για null κλειδιά/τιμές μέσα στο map
                            logger.warning("Master: Null key or value found in partial aggregation map from a worker for " + aggregationRequestType + ". Key: " + key + ", Value: " + value);
                            continue;
                        }
                        finalAggregatedSales.put(key, finalAggregatedSales.getOrDefault(key, 0.0) + value);
                    }
                }
            }

            for (Map.Entry<String, Double> entry : finalAggregatedSales.entrySet()) { // Υπολόγισε το total από το finalAggregatedSales
                grandTotal += entry.getValue();
            }

            // Μην προσθέτεις το "total" αν δεν υπάρχουν άλλα δεδομένα, εκτός αν το ζητάει ρητά η εργασία για την περίπτωση 0 πωλήσεων
            if (!finalAggregatedSales.isEmpty() || (partialResultsList.isEmpty() && !workers.isEmpty()) ) {
                finalAggregatedSales.put("total", grandTotal);
            }


            Response.Status responseStatus = (partialResultsList.size() < workers.size() && !workers.isEmpty()) ? Response.Status.PARTIAL_SUCCESS : Response.Status.SUCCESS;
            String message = responseStatus == Response.Status.PARTIAL_SUCCESS ?
                    "Aggregation may be incomplete. Received results from " + partialResultsList.size() + "/" + workers.size() + " workers." :
                    "Aggregation complete.";

            logger.info("Master: " + message + " Final " + aggregationRequestType + " map size (incl. total if any): " + finalAggregatedSales.size());
            sendResponse(new Response(responseStatus, message, finalAggregatedSales));

        } catch (Exception e) {
            logger.log(Level.SEVERE, "Master: CRITICAL error during reduce phase of aggregation " + aggregationRequestType, e);
            sendResponse(new Response(Response.Status.FAILED, "Server error during aggregation data processing.", null));
        }
    }


    private String initializeTaskOnReducer(int expectedWorkers) throws IOException, ClassNotFoundException {
        // ... (ο κώδικας παραμένει ίδιος)
        logger.fine("Connecting to Reducer at " + reducerHost + ":" + reducerPort + " to initialize task.");
        try (Socket reducerSocket = new Socket(reducerHost, reducerPort);
             ObjectOutputStream oosToReducer = new ObjectOutputStream(reducerSocket.getOutputStream());
             ObjectInputStream oisFromReducer = new ObjectInputStream(reducerSocket.getInputStream())) {

            oosToReducer.writeObject("INITIALIZE_REDUCE_TASK");
            oosToReducer.writeInt(expectedWorkers);
            oosToReducer.flush();

            Object response = oisFromReducer.readObject();
            if (response instanceof String) {
                return (String) response;
            }
            logger.warning("Reducer returned unexpected object for task ID: " + response);
            return null;
        }
    }

    private List<Store> getResultsFromReducer(String taskId) throws IOException, ClassNotFoundException {
        // ... (ο κώδικας παραμένει ίδιος)
        logger.fine("Connecting to Reducer at " + reducerHost + ":" + reducerPort + " to get results for task " + taskId);
        try (Socket reducerSocket = new Socket(reducerHost, reducerPort);
             ObjectOutputStream oosToReducer = new ObjectOutputStream(reducerSocket.getOutputStream());
             ObjectInputStream oisFromReducer = new ObjectInputStream(reducerSocket.getInputStream())) {

            reducerSocket.setSoTimeout((int)GET_REDUCER_RESULT_TIMEOUT_MS);

            oosToReducer.writeObject("GET_REDUCE_RESULT");
            oosToReducer.writeObject(taskId);
            oosToReducer.flush();

            Object response = oisFromReducer.readObject();
            if (response instanceof List) {
                @SuppressWarnings("unchecked")
                List<Store> results = (List<Store>) response;
                return results;
            } else if (response instanceof String && (response.equals("TASK_NOT_FOUND_OR_NOT_COMPLETE") || response.equals("TASK_TIMED_OUT_ON_REDUCER") || response.equals("TASK_UNKNOWN_STATE") || response.equals("TASK_INTERRUPTED"))) {
                logger.warning("Reducer status for task " + taskId + ": " + response);
                return new ArrayList<>();
            }
            logger.warning("Reducer returned unexpected data type for results of task " + taskId + ": " + (response != null ? response.getClass().getName() + " Value: "+response : "null"));
            return null;
        } catch (java.net.SocketTimeoutException e) {
            logger.log(Level.WARNING, "Timeout waiting for results from Reducer for task " + taskId, e);
            return null;
        }
    }

    private void handlePurchaseRequest(PurchaseRequest purchase) {
        // ... (ο κώδικας παραμένει ίδιος)
        WorkerInfo targetWorker = master.getWorkerForStore(purchase.getStoreName());
        if (targetWorker == null) {
            logger.severe("No worker for purchase: Store " + purchase.getStoreName() + " not found or no worker assigned.");
            sendResponse(new Response(Response.Status.FAILED, "Internal Server Error: Store's worker not found.", null));
            return;
        }
        logger.info("Forwarding purchase for " + purchase.getStoreName() + " to Worker " + targetWorker.getId());
        try (Socket workerSocket = new Socket(targetWorker.getHost(), targetWorker.getPort());
             ObjectOutputStream workerOut = new ObjectOutputStream(workerSocket.getOutputStream());
             ObjectInputStream workerIn = new ObjectInputStream(workerSocket.getInputStream())) {
            workerOut.writeObject(RequestType.PURCHASE_PRODUCTS);
            workerOut.writeObject(purchase);
            workerOut.flush();
            Response workerResponse = (Response) workerIn.readObject();
            logger.info("Received purchase response from Worker " + targetWorker.getId() + ": " + workerResponse);
            sendResponse(workerResponse);
        } catch (IOException | ClassNotFoundException e) {
            logger.log(Level.SEVERE, "Failed communication with Worker " + targetWorker.getId() + " for purchase at " + purchase.getStoreName(), e);
            sendResponse(new Response(Response.Status.FAILED, "Error processing purchase via worker.", null));
        }
    }

    private void sendResponse(Response response) {
        logger.fine("Attempting to send response to client " + clientSocket.getInetAddress() + ": " + response);
        if (clientSocket.isClosed() || out == null) {
            logger.warning("Cannot send response, client socket is closed or output stream is null for " + clientSocket.getInetAddress());
            return;
        }
        try {
            if (!clientSocket.isOutputShutdown()) {
                out.writeObject(response);
                out.flush();
                logger.info("Successfully sent response to client " + clientSocket.getInetAddress() + ": " + response.getStatus());
            } else {
                logger.warning("Output stream was shut down for " + clientSocket.getInetAddress() + ". Cannot send response.");
            }
        } catch (IOException e) {
            // Αυτό είναι ένα κρίσιμο σημείο. Αν η αποστολή αποτύχει, ο client θα πάρει EOFException.
            logger.log(Level.SEVERE, "CRITICAL: IOException while sending response to client " + clientSocket.getInetAddress() + ". Client will likely get EOF. Error: " + e.getMessage(), e);
            // Δεν κλείνουμε τη σύνδεση εδώ, το finally block θα το κάνει.
        } catch (Exception e) {
            logger.log(Level.SEVERE, "CRITICAL: Unexpected error while sending response to client " + clientSocket.getInetAddress() + ". Error: " + e.getMessage(), e);
        }
    }

    private void closeConnection() {
        // ... (ο κώδικας παραμένει ίδιος)
        try {
            if (in != null) in.close();
        } catch (IOException e) {
            logger.log(Level.WARNING, "Error closing input stream for " + clientSocket.getInetAddress(), e);
        }
        try {
            if (out != null) out.close();
        } catch (IOException e) {
            logger.log(Level.WARNING, "Error closing output stream for " + clientSocket.getInetAddress(), e);
        }
        try {
            if (clientSocket != null && !clientSocket.isClosed()) clientSocket.close();
        } catch (IOException e) {
            logger.log(Level.WARNING, "Error closing client socket for " + clientSocket.getInetAddress(), e);
        }
        logger.fine("Client connection resources closed for: " + clientSocket.getInetAddress());
    }
}