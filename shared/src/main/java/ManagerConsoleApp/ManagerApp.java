package ManagerConsoleApp;

import dto.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.Socket;
import java.net.UnknownHostException;
import java.util.Map;
import java.util.Scanner;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.io.File; // Πρόσθεσε αυτό αν δεν υπάρχει
import java.io.FileInputStream; // Πρόσθεσε αυτό
import java.io.ByteArrayOutputStream; // Πρόσθεσε αυτό
import java.nio.charset.StandardCharsets; // Πρόσθεσε αυτό για τον ορισμό charset



public class ManagerApp {
    private static final Logger logger = Logger.getLogger(ManagerApp.class.getName());
    private final String masterHost;
    private final int masterPort;
    private Socket socket;
    private ObjectOutputStream out;
    private ObjectInputStream in;
    private final Scanner consoleScanner;

    public ManagerApp(String host, int port) {
        this.masterHost = host;
        this.masterPort = port;
        this.consoleScanner = new Scanner(System.in);
    }

    public boolean connectToMaster() {
        try {
            // Κλείσε την προηγούμενη σύνδεση αν υπάρχει
            if (socket != null && !socket.isClosed()) {
                closeConnection();
            }
            socket = new Socket(masterHost, masterPort);
            out = new ObjectOutputStream(socket.getOutputStream()); // Output πρώτα
            in = new ObjectInputStream(socket.getInputStream());  // Μετά Input
            logger.info("Connected to Master at " + masterHost + ":" + masterPort);
            return true;
        } catch (UnknownHostException e) {
            logger.log(Level.SEVERE, "Master host not found: " + masterHost, e);
            return false;
        } catch (IOException e) {
            logger.log(Level.SEVERE, "Couldn't connect to Master at " + masterHost + ":" + masterPort, e);
            return false;
        }
    }

    private void handleAddStore() {
        System.out.println("\n--- Adding New Store from JSON ---");
        System.out.print("Enter the full path to the store's JSON file: ");
        String jsonFilePath = consoleScanner.nextLine();

        try {
            // --- ΑΡΧΗ ΑΛΛΑΓΗΣ ---
            File file = new File(jsonFilePath);
            FileInputStream fis = new FileInputStream(file);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int length;
            while ((length = fis.read(buffer)) != -1) {
                baos.write(buffer, 0, length);
            }
            fis.close();
            baos.close();
            String jsonContent = new String(baos.toByteArray(), StandardCharsets.UTF_8); // Χρησιμοποίησε UTF-8 ή το encoding του αρχείου σου
            // --- ΤΕΛΟΣ ΑΛΛΑΓΗΣ ---

            JSONObject storeJson = new JSONObject(jsonContent);
            String name = storeJson.getString("StoreName");
            double lat = storeJson.getDouble("Latitude");
            double lon = storeJson.getDouble("Longitude");
            String category = storeJson.getString("FoodCategory");
            int stars = storeJson.getInt("Stars");
            int votes = storeJson.getInt("NoOfVotes");
            String logoPath = storeJson.getString("StoreLogo");
            Store newStore = new Store(name, lat, lon, category, stars, votes, logoPath);
            JSONArray productsJsonArray = storeJson.getJSONArray("Products");
            for (int i = 0; i < productsJsonArray.length(); i++) {
                JSONObject productJson = productsJsonArray.getJSONObject(i);
                String prodName = productJson.getString("ProductName");
                String prodType = productJson.getString("ProductType");
                int stock = productJson.optInt("Available Amount", 0);
                double price = productJson.getDouble("Price");
                Product product = new Product(prodName, prodType, stock, price);
                product.setAvailable(true);
                newStore.addProduct(product);
            }
            System.out.println("Parsed JSON successfully. Sending store data to Master...");
            sendRequest(newStore);
        } catch (IOException e) {
            System.err.println("Error reading JSON file: " + e.getMessage());
            logger.log(Level.SEVERE, "Could not read JSON file: " + jsonFilePath, e);
        } catch (org.json.JSONException e) {
            System.err.println("Error parsing JSON content: " + e.getMessage());
            System.err.println("Please ensure the JSON file structure is correct. Example:\n" + getExampleJson());
            logger.log(Level.SEVERE, "JSON parsing error", e);
        } catch (Exception e) {
            System.err.println("An unexpected error occurred: " + e.getMessage());
            logger.log(Level.SEVERE, "Error in handleAddStore", e);
        }
    }
    private String getExampleJson() {
        return "{\n" +
                "  \"StoreName\": \"Example Pizzeria\",\n" +
                "  \"Latitude\": 37.99,\n" +
                "  \"Longitude\": 23.73,\n" +
                "  \"FoodCategory\": \"pizzeria\",\n" +
                "  \"Stars\": 4,\n" +
                "  \"NoOfVotes\": 50,\n" +
                "  \"StoreLogo\": \"/path/logos/pizzeria.png\",\n" +
                "  \"Products\": [\n" +
                "    {\n" +
                "      \"ProductName\": \"margarita\",\n" +
                "      \"ProductType\": \"pizza\",\n" +
                "      \"Available Amount\": 50,\n" +
                "      \"Price\": 8.5\n" +
                "    }\n" +
                "  ]\n" +
                "}";
    }
    private void handleAddProduct() {
        try {
            System.out.println("\n--- Add Product to Existing Store ---");
            System.out.print("Enter Store Name: ");
            String storeName = consoleScanner.nextLine();
            System.out.print("New Product Name: ");
            String prodName = consoleScanner.nextLine();
            System.out.print("New Product Type (e.g., pizza, salad, drink): ");
            String prodType = consoleScanner.nextLine();
            System.out.print("Initial Available Amount: ");
            int stock = Integer.parseInt(consoleScanner.nextLine());
            System.out.print("Price: ");
            double price = Double.parseDouble(consoleScanner.nextLine());
            Product newProduct = new Product(prodName, prodType, stock, price);
            AddProductRequest request = new AddProductRequest(storeName, newProduct);
            sendRequest(request);
        } catch (NumberFormatException e) {
            System.err.println("Invalid number format for stock or price.");
        } catch (Exception e) {
            System.err.println("An error occurred: " + e.getMessage());
            logger.log(Level.WARNING, "Error in handleAddProduct", e);
        }
    }
    private void handleUpdateStock() {
        try {
            System.out.println("\n--- Update Product Stock ---");
            System.out.print("Enter Store Name: ");
            String storeName = consoleScanner.nextLine();
            System.out.print("Enter Product Name to Update: ");
            String productName = consoleScanner.nextLine();
            System.out.print("Enter New Stock Amount: ");
            int newStock = Integer.parseInt(consoleScanner.nextLine());
            if (newStock < 0) {
                System.err.println("Stock cannot be negative.");
                return;
            }
            UpdateStockRequest request = new UpdateStockRequest(storeName, productName, newStock);
            sendRequest(request);
        } catch (NumberFormatException e) {
            System.err.println("Invalid number format for stock.");
        } catch (Exception e) {
            System.err.println("An error occurred: " + e.getMessage());
            logger.log(Level.WARNING, "Error in handleUpdateStock", e);
        }
    }
    private void handleRemoveProduct() {
        try {
            System.out.println("\n--- Remove Product from Store (Mark as Unavailable) ---");
            System.out.print("Enter Store Name: ");
            String storeName = consoleScanner.nextLine();
            System.out.print("Enter Product Name to Remove: ");
            String productName = consoleScanner.nextLine();

            if (storeName.trim().isEmpty() || productName.trim().isEmpty()) {
                System.err.println("Store name and product name cannot be empty.");
                return;
            }
            RemoveProductRequest request = new RemoveProductRequest(storeName, productName);
            sendRequest(request);
        } catch (Exception e) {
            System.err.println("An error occurred: " + e.getMessage());
            logger.log(Level.WARNING, "Error in handleRemoveProduct", e);
        }
    }
    private void handleDisplaySalesPerProductInStore() { // Άλλαξε όνομα για σαφήνεια
        try {
            System.out.println("\n--- Display Total Sales per Product for a Specific Store ---");
            System.out.print("Enter Store Name: ");
            String storeName = consoleScanner.nextLine();

            if (storeName.trim().isEmpty()) {
                System.err.println("Store name cannot be empty.");
                return;
            }
            GetStoreProductSalesRequest request = new GetStoreProductSalesRequest(storeName);
            sendRequest(request);
        } catch (Exception e) {
            System.err.println("An error occurred: " + e.getMessage());
            logger.log(Level.WARNING, "Error in handleDisplaySalesPerProductInStore", e);
        }
    }

    // --- ΝΕΕΣ ΜΕΘΟΔΟΙ ΓΙΑ AGGREGATION ---
    private void handleDisplayTotalSalesByFoodCategory() {
        System.out.println("\n--- Displaying Total Sales by Food Category (All Stores) ---");
        System.out.println("Fetching sales data by food category from Master...");
        // Στέλνουμε το enum RequestType απευθείας, υποθέτοντας ότι η ClientHandler το διαχειρίζεται
        sendRequest(RequestType.GET_AGGREGATED_SALES_BY_FOOD_CATEGORY);
    }

    private void handleDisplayTotalSalesByProductCategory() {
        System.out.println("\n--- Displaying Total Sales by Product Category (All Stores) ---");
        System.out.println("Fetching sales data by product category from Master...");
        sendRequest(RequestType.GET_AGGREGATED_SALES_BY_PRODUCT_CATEGORY);
    }
    // --- ΤΕΛΟΣ ΝΕΩΝ ΜΕΘΟΔΩΝ ---

    private void displayMenu() {
        System.out.println("\n--- Manager Console Menu ---");
        System.out.println("1. Add New Store (from JSON file)");
        System.out.println("2. Add Product to Existing Store");
        System.out.println("3. Update Product Stock in Store");
        System.out.println("4. Remove Product from Store");
        System.out.println("5. Display Sales per Product in Specific Store"); // Ενημερωμένο όνομα
        System.out.println("6. Display Total Sales by Food Category (All Stores)"); // Νέα επιλογή
        System.out.println("7. Display Total Sales by Product Category (All Stores)"); // Νέα επιλογή
        System.out.println("----------------------------");
        System.out.println("0. Exit");
        System.out.println("----------------------------");
    }

    public void run() {
        if (!connectToMaster()) {
            System.err.println("Initial connection failed. Please check Master server and try again.");
            // Δεν βγαίνουμε αμέσως, ο χρήστης μπορεί να προσπαθήσει ξανά μέσω του μενού
            // ή η sendRequest θα προσπαθήσει να ξανασυνδεθεί.
        }

        int choice;
        do {
            displayMenu();
            System.out.print("Enter your choice: ");
            try {
                String line = consoleScanner.nextLine();
                choice = Integer.parseInt(line);
            } catch (NumberFormatException e) {
                choice = -1; // Θέσε μια μη έγκυρη επιλογή για να εμφανιστεί το default μήνυμα
            }

            switch (choice) {
                case 1: handleAddStore(); break;
                case 2: handleAddProduct(); break;
                case 3: handleUpdateStock(); break;
                case 4: handleRemoveProduct(); break;
                case 5: handleDisplaySalesPerProductInStore(); break;
                case 6: handleDisplayTotalSalesByFoodCategory(); break; // Νέα περίπτωση
                case 7: handleDisplayTotalSalesByProductCategory(); break; // Νέα περίπτωση
                case 0: System.out.println("Exiting Manager App..."); break;
                default: System.out.println("Invalid choice. Please try again.");
            }
            if (choice >= 1 && choice <= 7) { // Ενημέρωσε το όριο
                System.out.println("\nPress Enter to continue...");
                consoleScanner.nextLine();
            }
        } while (choice != 0);
        closeConnection();
        consoleScanner.close();
    }

    private void sendRequest(Serializable requestObject) {
        if (out == null || socket == null || socket.isClosed()) { // Έλεγχος και για socket
            System.err.println("Not connected to Master. Attempting to reconnect...");
            if (!connectToMaster()) {
                System.err.println("Failed to reconnect to Master. Request aborted.");
                return;
            }
            System.out.println("Reconnected successfully. Resending request...");
        }
        try {
            System.out.println("Sending request to Master: " + requestObject.toString());
            out.writeObject(requestObject);
            out.flush();
            // out.reset(); // Εξετάστε αν χρειάζεται για διαδοχικά αιτήματα στην ίδια σύνδεση
            receiveResponse();
        } catch (IOException e) {
            logger.log(Level.SEVERE, "Failed to send request to Master", e);
            System.err.println("Error communicating with Master: " + e.getMessage());
            System.err.println("Connection may have been lost. Please try again or restart the app.");
            closeConnection(); // Κλείσε τη σύνδεση σε περίπτωση σφάλματος αποστολής
        }
    }

    @SuppressWarnings("unchecked") // Για το cast σε Map
    private void receiveResponse() {
        if (in == null) {
            System.err.println("Cannot receive response, input stream is null (not connected?).");
            return;
        }
        try {
            Response response = (Response) in.readObject();
            System.out.println("\n--- Server Response ---");
            System.out.println("Status: " + response.getStatus());
            System.out.println("Message: " + response.getMessage());
            if (response.getData() != null) {
                if (response.getData() instanceof Map) { // Ειδικός χειρισμός για τα αποτελέσματα aggregation
                    Map<String, Object> dataMap = (Map<String, Object>) response.getData();
                    System.out.println("Data (Aggregated Sales):");
                    // Εμφάνιση των αποτελεσμάτων με το "total" στο τέλος, αν υπάρχει
                    Object totalValue = dataMap.remove("total"); // Αφαίρεσε προσωρινά το total

                    for (Map.Entry<String, Object> entry : dataMap.entrySet()) {
                        // Έλεγχος αν η τιμή είναι Double για να την εμφανίσεις με format
                        if (entry.getValue() instanceof Double) {
                            System.out.printf("  %s: %.2f\n", entry.getKey(), (Double)entry.getValue());
                        } else {
                            System.out.println("  " + entry.getKey() + ": " + entry.getValue());
                        }
                    }
                    if (totalValue != null) {
                        if (totalValue instanceof Double) {
                            System.out.printf("  total: %.2f\n", (Double)totalValue);
                        } else {
                            System.out.println("  total: " + totalValue);
                        }
                    }
                } else {
                    System.out.println("Data: " + response.getData().toString());
                }
            }
            System.out.println("----------------------");
        } catch (IOException | ClassNotFoundException e) {
            logger.log(Level.SEVERE, "Failed to receive or parse response from Master", e);
            System.err.println("Error receiving response from Master: " + e.getMessage());
            System.err.println("Connection may have been lost. Please try again or restart the app.");
            closeConnection(); // Κλείσε τη σύνδεση σε περίπτωση σφάλματος λήψης
        }
    }

    private void closeConnection() {
        try {
            if (in != null) { in.close(); in = null; }
            if (out != null) { out.close(); out = null; }
            if (socket != null && !socket.isClosed()) { socket.close(); socket = null; }
            logger.info("Connection to Master closed.");
        } catch (IOException e) {
            logger.log(Level.WARNING, "Error closing connection resources", e);
        } finally {
            // Βεβαιώσου ότι είναι όλα null, ακόμα κι αν το close απέτυχε
            in = null;
            out = null;
            socket = null;
        }
    }

    public static void main(String[] args) {
        String host = "localhost";
        int port = 5001; // Default port του Master
        if (args.length >= 2) {
            host = args[0];
            try {
                port = Integer.parseInt(args[1]);
            } catch (NumberFormatException e) {
                System.err.println("Invalid port: " + args[1] + ". Using default " + port + ".");
            }
        } else if (args.length == 1) {
            host = args[0];
        }
        System.out.println("ManagerApp attempting to connect to Master at " + host + ":" + port);
        ManagerApp app = new ManagerApp(host, port);
        app.run();
    }
}