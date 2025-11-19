package worker;

import dto.*;
import java.io.*;
import java.net.Socket;
import java.net.SocketException;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.Map;

public class MasterHandler implements Runnable {
    private static final Logger logger = Logger.getLogger(MasterHandler.class.getName());
    private final Socket systemMasterSocket; // Σύνδεση από τον Master του συστήματος
    private final StoreRepository storeRepository;
    private ObjectInputStream inFromSystemMaster;
    private ObjectOutputStream outToSystemMaster;

    public MasterHandler(Socket socket, StoreRepository repository) {
        this.systemMasterSocket = socket;
        this.storeRepository = repository;
    }

    @Override
    public void run() {
        try {
            outToSystemMaster = new ObjectOutputStream(systemMasterSocket.getOutputStream());
            inFromSystemMaster = new ObjectInputStream(systemMasterSocket.getInputStream());

            RequestType requestType = (RequestType) inFromSystemMaster.readObject();
            logger.info("Worker: Received request type from SystemMaster: " + requestType);

            switch (requestType) {
                case ADD_STORE:
                    Store storeToAdd = (Store) inFromSystemMaster.readObject();
                    storeRepository.addOrUpdateStore(storeToAdd);
                    sendResponseToSystemMaster(new Response(Response.Status.SUCCESS, "Store added/updated by worker.", null));
                    break;
                case SEARCH_STORES:
                    SearchWorkerTask searchTask = (SearchWorkerTask) inFromSystemMaster.readObject();
                    logger.info("Worker: Received SearchWorkerTask ID: " + searchTask.getTaskId() + 
                                " for Reducer: " + searchTask.getReducerHost() + ":" + searchTask.getReducerPort());

                    List<Store> localResults = storeRepository.findStoresMatchingCriteria(searchTask.getFilterCriteria());
                    logger.info("Worker: Found " + localResults.size() + " stores locally for task " + searchTask.getTaskId());

                    sendResultsToReducer(searchTask.getReducerHost(), searchTask.getReducerPort(), searchTask.getTaskId(), localResults);
                    
                    outToSystemMaster.writeObject("ACK_SEARCH_TASK_RECEIVED"); // ACK προς τον SystemMaster
                    outToSystemMaster.flush();
                    break;
                case PURCHASE_PRODUCTS:
                     PurchaseRequest purchase = (PurchaseRequest) inFromSystemMaster.readObject();
                     Response purchaseResponse = storeRepository.processPurchase(purchase);
                     sendResponseToSystemMaster(purchaseResponse);
                     break;
                case ADD_PRODUCT:
                     AddProductRequest addReq = (AddProductRequest) inFromSystemMaster.readObject();
                     Response addResp = storeRepository.addProductToStore(addReq.getStoreName(), addReq.getNewProduct());
                     sendResponseToSystemMaster(addResp);
                     break;
                case UPDATE_STOCK:
                     UpdateStockRequest stockReq = (UpdateStockRequest) inFromSystemMaster.readObject();
                     Response stockResp = storeRepository.updateProductStock(stockReq.getStoreName(), stockReq.getProductName(), stockReq.getNewStock());
                     sendResponseToSystemMaster(stockResp);
                     break;
                case RATE_STORE:
                     RateStoreRequest rateReq = (RateStoreRequest) inFromSystemMaster.readObject();
                     Response rateResp = storeRepository.addRating(rateReq.getStoreName(), rateReq.getRating());
                     sendResponseToSystemMaster(rateResp);
                     break;
                case REMOVE_PRODUCT:
                    RemoveProductRequest removeReq = (RemoveProductRequest) inFromSystemMaster.readObject();
                    Response removeResp = storeRepository.removeProductFromStore(removeReq.getStoreName(), removeReq.getProductName());
                    sendResponseToSystemMaster(removeResp);
                    break;
                case GET_STORE_PRODUCT_SALES:
                    GetStoreProductSalesRequest salesReq = (GetStoreProductSalesRequest) inFromSystemMaster.readObject();
                    Response salesResp = storeRepository.getSalesPerProduct(salesReq.getStoreName());
                    sendResponseToSystemMaster(salesResp);
                    break;
                case GET_AGGREGATED_SALES_BY_FOOD_CATEGORY:
                    Map<String, Double> foodCategorySales = storeRepository.getSalesByFoodCategory();
                    // Στείλε αυτό το Map πίσω στον Master (ή στον Reducer)
                    sendResponseToSystemMaster(new Response(Response.Status.SUCCESS, "Worker food category sales data.", foodCategorySales));
                    break;

                case GET_AGGREGATED_SALES_BY_PRODUCT_CATEGORY:
                    Map<String, Double> productCategorySales = storeRepository.getSalesByProductCategory();
                    // Στείλε αυτό το Map πίσω στον Master (ή στον Reducer)
                    sendResponseToSystemMaster(new Response(Response.Status.SUCCESS, "Worker product category sales data.", productCategorySales));
                    break;
                default:
                    logger.warning("Worker: Unknown request type received from SystemMaster: " + requestType);
                    // Optionally send an error response back to SystemMaster
                    // sendResponseToSystemMaster(new Response(Response.Status.FAILED, "Unknown request type by worker", null));
                    break;
            }

        } catch (EOFException | SocketException e) {
            // Handle cases where SystemMaster might disconnect abruptly or the socket closes.
            if (Thread.currentThread().isInterrupted()) {
                 logger.info("Worker: MasterHandler thread interrupted, likely during shutdown for " + systemMasterSocket.getInetAddress());
            } else if (e.getMessage() != null && (e.getMessage().contains("Connection reset") || e.getMessage().contains("Socket closed"))) {
                 logger.info("Worker: Connection to SystemMaster " + systemMasterSocket.getInetAddress() + " reset or closed.");
            } else {
                 logger.log(Level.INFO, "Worker: SystemMaster disconnected or connection error with " + systemMasterSocket.getInetAddress(), e);
            }
        } catch (IOException | ClassNotFoundException e) {
            if (Thread.currentThread().isInterrupted()) {
                logger.info("Worker: MasterHandler I/O or ClassNotFound exception likely due to interrupt for " + systemMasterSocket.getInetAddress());
            } else {
                logger.log(Level.SEVERE, "Worker: Error handling SystemMaster connection " + systemMasterSocket.getInetAddress(), e);
            }
        } finally {
            closeConnectionToSystemMaster();
        }
    }

    private void sendResultsToReducer(String reducerHost, int reducerPort, String taskId, List<Store> results) {
        logger.info("Worker: Attempting to send " + results.size() + " results for task " + taskId + " to Reducer at " + reducerHost + ":" + reducerPort);
        try (Socket reducerSocket = new Socket(reducerHost, reducerPort);
             ObjectOutputStream oosToReducer = new ObjectOutputStream(reducerSocket.getOutputStream());
             ObjectInputStream oisFromReducer = new ObjectInputStream(reducerSocket.getInputStream())) {

            oosToReducer.writeObject("SUBMIT_WORKER_DATA");
            oosToReducer.writeObject(taskId);
            oosToReducer.writeObject(results);
            oosToReducer.flush();

            String ack = (String) oisFromReducer.readObject();
            logger.info("Worker: Received ACK from Reducer for task " + taskId + ": " + ack);

        } catch (IOException | ClassNotFoundException e) {
            logger.log(Level.SEVERE, "Worker: Failed to send results to Reducer for task " + taskId + " - " + e.getMessage(), e);

        }
    }

    private void sendResponseToSystemMaster(Response response) {
        if (systemMasterSocket.isClosed() || outToSystemMaster == null) {
            logger.warning("Worker: Cannot send response to SystemMaster, socket is closed or output stream is null.");
            return;
        }
        try {
            outToSystemMaster.writeObject(response);
            outToSystemMaster.flush();
        } catch (IOException e) {
            logger.log(Level.SEVERE, "Worker: Failed to send response to SystemMaster", e);
            closeConnectionToSystemMaster(); // Κλείσε τη σύνδεση αν αποτύχει η αποστολή
        }
    }

    private void closeConnectionToSystemMaster() {
        try {
            if (inFromSystemMaster != null) inFromSystemMaster.close();
            if (outToSystemMaster != null) outToSystemMaster.close();
            if (systemMasterSocket != null && !systemMasterSocket.isClosed()) systemMasterSocket.close();
        } catch (IOException e) {
            logger.log(Level.WARNING, "Worker: Error closing SystemMaster connection resources", e);
        }
        logger.fine("Worker: Closed connection to SystemMaster: " + (systemMasterSocket != null ? systemMasterSocket.getInetAddress() : "N/A"));
    }
}