package com.example.fooddeliveryapp.network;

import android.util.Log; // Για logging στο Android

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;

// Εισαγωγή των DTOs που θα στέλνεις/λαμβάνεις
import dto.FilterCriteria;
import dto.PurchaseRequest;
import dto.RateStoreRequest;
import dto.Response;

public class NetworkManager {

    private static final String TAG = "NetworkManager";
    private static final int CONNECTION_TIMEOUT = 5000;
    private static final int READ_TIMEOUT = 60000;

    private Socket socket;
    private ObjectOutputStream oos;
    private ObjectInputStream ois;
    private String host;
    private int port;

    public NetworkManager() {
    }


    public boolean connect(String host, int port) {

        disconnect();

        this.host = host;
        this.port = port;
        try {

            socket = new Socket();
            socket.connect(new InetSocketAddress(host, port), CONNECTION_TIMEOUT);
            socket.setSoTimeout(READ_TIMEOUT);

            oos = new ObjectOutputStream(socket.getOutputStream());
            ois = new ObjectInputStream(socket.getInputStream());

            Log.i(TAG, "Successfully connected to Master at " + host + ":" + port);
            return true;
        } catch (SocketTimeoutException e) {
            Log.e(TAG, "Connection timed out to " + host + ":" + port, e);
            socket = null;
            return false;
        } catch (IOException e) {
            Log.e(TAG, "Could not connect to Master at " + host + ":" + port, e);
            socket = null;
            return false;
        }
    }


    public boolean isConnected() {
        return socket != null && socket.isConnected() && !socket.isClosed() && oos != null && ois != null;
    }


    public void disconnect() {
        try {
            if (ois != null) {
                ois.close();
                ois = null;
            }
            if (oos != null) {
                oos.close();
                oos = null;
            }
            if (socket != null && !socket.isClosed()) {
                socket.close();
                socket = null;
                Log.i(TAG, "Disconnected from Master.");
            }
        } catch (IOException e) {
            Log.e(TAG, "Error while disconnecting from Master", e);
        } finally {
            ois = null;
            oos = null;
            socket = null;
        }
    }


    private Response sendRequestInternal(Object requestObject) {
        if (!isConnected()) {
            Log.e(TAG, "Cannot send request: Not connected.");
            return null;
        }

        try {
            Log.d(TAG, "Sending request: " + requestObject.toString());
            oos.writeObject(requestObject);
            oos.flush();

            Log.d(TAG, "Waiting for response...");
            Object responseObject = ois.readObject();

            if (responseObject instanceof Response) {
                Response response = (Response) responseObject;
                Log.d(TAG, "Received response: Status=" + response.getStatus() + ", Message=" + response.getMessage());
                return response;
            } else {
                Log.e(TAG, "Received unexpected object type: " + (responseObject != null ? responseObject.getClass().getName() : "null"));
                disconnect();
                return null;
            }
        } catch (SocketTimeoutException e) {
            Log.e(TAG, "Read timed out while waiting for response", e);
            disconnect();
            return null;
        } catch (IOException | ClassNotFoundException e) {
            Log.e(TAG, "Error during send/receive", e);
            disconnect();
            return null;
        }
    }


    public Response sendSearchRequest(FilterCriteria criteria) {
        return sendRequestInternal(criteria);
    }


    public Response sendPurchaseRequest(PurchaseRequest request) {
        return sendRequestInternal(request);
    }


    public Response sendRateRequest(RateStoreRequest request) {
        return sendRequestInternal(request);
    }




}