package worker;

import dto.*;


import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

public class StoreRepository {
    private static final Logger logger = Logger.getLogger(StoreRepository.class.getName());
    private final Map<String, Store> stores = new HashMap<>();

    public synchronized void addOrUpdateStore(Store store) {
        if (store.getPriceCategory() == null || store.getPriceCategory().isEmpty()) {
            store.calculateAndSetPriceCategory();
            logger.fine("Calculated price category for " + store.getStoreName() + ": " + store.getPriceCategory());
        }
        stores.put(store.getStoreName(), store);
        logger.info("Added/Updated store: " + store.getStoreName() + ". Total stores: " + stores.size());
    }
    public synchronized Store getStore(String storeName) {
        return stores.get(storeName);
    }

     public List<Store> findStoresMatchingCriteria(FilterCriteria criteria) {
        List<Store> results = new ArrayList<>();
        synchronized (stores) { // Συγχρονισμός κατά την πρόσβαση στο map των stores
            logger.fine("Starting map phase search. Filtering " + stores.size() + " local stores.");
            for (Store store : stores.values()) {
                if (matchesCriteria(store, criteria)) {
                    results.add(store);
                }
            }
        }
         logger.fine("Map phase search complete. Found " + results.size() + " matching stores locally.");
        return results;
    }

     private boolean matchesCriteria(Store store, FilterCriteria criteria) {
        double distance = DistanceCalculator.calculateDistance(
                criteria.getClientLatitude(), criteria.getClientLongitude(),
                store.getLatitude(), store.getLongitude()
        );
        if (distance > criteria.getRadiusKm()) {
             logger.finest(() -> store.getStoreName() + " rejected: distance " + distance + " > " + criteria.getRadiusKm());
            return false;
        }
        if (criteria.getFoodCategories() != null && !criteria.getFoodCategories().isEmpty()) {
            if (!criteria.getFoodCategories().contains(store.getFoodCategory())) {
                 logger.finest(() -> store.getStoreName() + " rejected: food category '" + store.getFoodCategory() + "' not in " + criteria.getFoodCategories());
                return false;
            }
        }
        if (criteria.getMinStars() > 0) {
            if (store.getStars() < criteria.getMinStars()) {
                 logger.finest(() -> store.getStoreName() + " rejected: stars " + store.getStars() + " < " + criteria.getMinStars());
                return false;
            }
        }
         if (store.getPriceCategory() == null || store.getPriceCategory().isEmpty()) {
             logger.warning("Store " + store.getStoreName() + " missing price category during filtering!");
             // Αν λείπει η κατηγορία τιμής, δεν μπορούμε να το φιλτράρουμε σωστά.
             // Θα μπορούσε να απορριφθεί ή να υπολογιστεί ad-hoc, αλλά η απόρριψη είναι ασφαλέστερη.
             return false;
         }
        if (criteria.getPriceCategories() != null && !criteria.getPriceCategories().isEmpty()) {
            if (!criteria.getPriceCategories().contains(store.getPriceCategory())) {
                 logger.finest(() -> store.getStoreName() + " rejected: price category '" + store.getPriceCategory() + "' not in " + criteria.getPriceCategories());
                return false;
            }
        }
         logger.finest(() -> store.getStoreName() + " matched criteria.");
        return true;
    }

    public Response processPurchase(PurchaseRequest request) {
        Store store = getStore(request.getStoreName());

        if (store == null) {
            logger.warning("Purchase failed: Store not found locally - " + request.getStoreName());
            return new Response(Response.Status.FAILED, "Store not found on this worker.", null);
        }

        synchronized (store) { // Κλείδωμα στο συγκεκριμένο store object
            logger.fine("Processing purchase for store: " + store.getStoreName() + " (Thread ID: " + Thread.currentThread().threadId() + ")"); // ΔΙΟΡΘΩΣΗ ΕΔΩ
            double totalCost = 0;
            Map<Product, Integer> productsToProcess = new HashMap<>();

            for (Map.Entry<String, Integer> item : request.getProductsToBuy().entrySet()) {
                String productName = item.getKey();
                int quantity = item.getValue();

                if (quantity <= 0) {
                    logger.warning("Purchase item ignored for " + store.getStoreName() + ": Invalid quantity (" + quantity + ") for product '" + productName + "'.");
                    continue;
                }

                Product product = store.findProduct(productName);

                if (product == null) {
                    logger.warning("Purchase FAILED for " + store.getStoreName() + ": Product '" + productName + "' not found.");
                    return new Response(Response.Status.FAILED, "Product not found: " + productName, null);
                }

                if (!product.isAvailable()) {
                    logger.warning("Purchase FAILED for " + store.getStoreName() + ": Product '" + productName + "' is marked as unavailable.");
                    return new Response(Response.Status.FAILED, "Product is unavailable: " + productName, null);
                }

                if (product.getAvailableAmount() < quantity) {
                    logger.warning("Purchase FAILED for " + store.getStoreName() + ": Insufficient stock for '" + productName + "'. Requested: " + quantity + ", Available: " + product.getAvailableAmount());
                    return new Response(Response.Status.FAILED,
                            "Insufficient stock for: " + productName + ". Available: " + product.getAvailableAmount() + ", Requested: " + quantity,
                            null);
                }
                productsToProcess.put(product, quantity);
                totalCost += product.getPrice() * quantity;
            }

            if (productsToProcess.isEmpty() && !request.getProductsToBuy().isEmpty()) {
                logger.warning("Purchase request for " + store.getStoreName() + " contained only items with invalid quantity.");
                return new Response(Response.Status.FAILED, "No valid items in purchase request.", null);
            }

             logger.fine("Stock verified for all items in purchase for " + store.getStoreName() + ". Proceeding with updates.");

            for (Map.Entry<Product, Integer> entry : productsToProcess.entrySet()) {
                 Product product = entry.getKey();
                 int quantity = entry.getValue();

                 int newStock = product.getAvailableAmount() - quantity;
                 product.setAvailableAmount(newStock);
                 logger.finest(()-> "Decreased stock for " + product.getProductName() + " in " + store.getStoreName() + " by " + quantity + ". New stock: " + newStock);

                 product.addSoldCount(quantity);
                 logger.finest(()-> "Updated sales for " + product.getProductName() + " in " + store.getStoreName() + " by " + quantity + ". New total sold: " + product.getTotalSold());
            }

            store.addRevenue(totalCost);
             logger.fine("Updated total revenue for " + store.getStoreName() + " by " + String.format("%.2f", totalCost) + ". New total: " + String.format("%.2f", store.getTotalRevenue()));

             logger.info("Purchase successful for store: " + store.getStoreName() + " (Total cost: " + String.format("%.2f", totalCost) + ")");
            return new Response(Response.Status.SUCCESS, "Purchase processed successfully. Total Cost: " + String.format("%.2f", totalCost) + "€", totalCost);
        }
    }

      public Response removeProductFromStore(String storeName, String productName) {
        Store store = getStore(storeName);
        if (store == null) {
            logger.log(Level.WARNING, "[REMOVE PROD FAILED] Store not found: {0}", storeName);
            return new Response(Response.Status.FAILED, "Store not found: " + storeName, null);
        }

        synchronized (store) {
            Product product = store.findProduct(productName);
            if (product == null) {
                 logger.log(Level.WARNING, "[REMOVE PROD FAILED] Store: {0}, Product not found: {1}", new Object[]{storeName, productName});
                return new Response(Response.Status.FAILED, "Product not found: " + productName + " in store " + storeName, null);
            }

            if (!product.isAvailable()) {
                 logger.log(Level.INFO, "[REMOVE PROD] Store: {0}, Product already marked as unavailable: {1}", new Object[]{storeName, productName});
                 return new Response(Response.Status.SUCCESS, "Product was already unavailable.", null);
            }

            product.setAvailable(false); // Σημείωσε το προϊόν ως μη διαθέσιμο
            logger.log(Level.INFO, "[REMOVE PROD SUCCESS] Store: {0}, Marked product as unavailable: {1}", new Object[]{storeName, productName});

            // Δεν υπολογίζουμε ξανά την κατηγορία τιμής εδώ, καθώς το προϊόν υπάρχει για manager queries.
            return new Response(Response.Status.SUCCESS, "Product marked as unavailable successfully.", null);
        }
    }

   public Response addProductToStore(String storeName, Product product) { // Η μέθοδος είναι ήδη synchronized σε επίπεδο StoreRepository
       Store store = getStore(storeName); // Το getStore είναι synchronized
       if (store == null) {
           return new Response(Response.Status.FAILED, "Store not found: " + storeName, null);
       }
       // Κλείδωμα στο συγκεκριμένο store object για τροποποιήσεις
       synchronized(store) {
            if (store.findProduct(product.getProductName()) != null) {
                return new Response(Response.Status.FAILED, "Product already exists: " + product.getProductName(), null);
            }
           store.addProduct(product); // Η addProduct ενημερώνει και την product list
           store.calculateAndSetPriceCategory(); // Υπολογισμός κατηγορίας τιμής μετά την προσθήκη
           logger.info("Added product " + product.getProductName() + " to store " + storeName + ". New price category: " + store.getPriceCategory());
       }
       return new Response(Response.Status.SUCCESS, "Product added.", null);
   }

   public Response updateProductStock(String storeName, String productName, int newStock) { // Η μέθοδος είναι ήδη synchronized σε επίπεδο StoreRepository
       Store store = getStore(storeName);
        if (store == null) {
           return new Response(Response.Status.FAILED, "Store not found: " + storeName, null);
       }
        synchronized(store) { // Κλείδωμα στο συγκεκριμένο store object
            Product product = store.findProduct(productName);
             if (product == null) {
                return new Response(Response.Status.FAILED, "Product not found: " + productName, null);
            }
            if (newStock < 0) {
                 return new Response(Response.Status.FAILED, "New stock cannot be negative.", null);
            }
            product.setAvailableAmount(newStock);
            logger.info("Updated stock for " + productName + " in store " + storeName + " to " + newStock);
        }
        return new Response(Response.Status.SUCCESS, "Stock updated.", null);
   }

    public Response addRating(String storeName, int rating) {
        if (rating < 1 || rating > 5) {
            return new Response(Response.Status.FAILED, "Invalid rating value (must be 1-5).", null);
        }
        Store store = getStore(storeName);
        if (store == null) {
            logger.warning("Rating failed: Store not found locally - " + storeName);
            return new Response(Response.Status.FAILED, "Store not found on this worker.", null);
        }
        synchronized (store) { // Κλείδωμα στο συγκεκριμένο store object
            // Η γραμμή που χρησιμοποιεί το threadId() έχει ήδη διορθωθεί
            logger.fine("Processing rating for store: " + store.getStoreName() + " (Thread ID: " + Thread.currentThread().threadId() + ")");
            int currentVotes = store.getNoOfVotes();
            double currentAvgStars = store.getStars(); // Αυτό είναι ήδη int στην κλάση Store
            
            // Υπολογισμός νέου μέσου όρου
            // (average * count_old + new_rating) / (count_old + 1)
            // Επειδή το store.getStars() είναι int, πρέπει να προσέχουμε τους τύπους.
            double currentTotalStarSum = (double)currentAvgStars * currentVotes; // Προσωρινή μετατροπή για υπολογισμό

            int newVoteCount = currentVotes + 1;
            double newTotalStarSum = currentTotalStarSum + rating;
            double newAverageStarsDouble = (newVoteCount == 0) ? 0 : newTotalStarSum / newVoteCount;

            // Στρογγυλοποίηση και περιορισμός στο 1-5
            int newStarsInt = (int) Math.round(newAverageStarsDouble);
            newStarsInt = Math.max(1, Math.min(5, newStarsInt)); // Εξασφάλιση ότι είναι 1-5

            store.setStars(newStarsInt); // Το setStars δέχεται int
            store.setNoOfVotes(newVoteCount);
            logger.info("Rating added for " + storeName + ". New avg stars (rounded): " + newStarsInt + ", Total votes: " + newVoteCount);
            return new Response(Response.Status.SUCCESS, "Rating submitted successfully.", null);
        }
    }

     public Response getSalesPerProduct(String storeName) {
         Store store = getStore(storeName);
         if (store == null) {
              logger.log(Level.WARNING, "[GET SALES FAILED] Store not found: {0}", storeName);
             return new Response(Response.Status.FAILED, "Store not found: " + storeName, null);
         }

         Map<String, Integer> salesData = new LinkedHashMap<>();
         synchronized (store) { // Κλείδωμα στο store για ασφαλή πρόσβαση στα προϊόντα
             List<Product> products = store.getProducts();
             if (products != null) {
                 for (Product product : products) {
                     if (product != null) {
                         salesData.put(product.getProductName(), product.getTotalSold());
                     }
                 }
             }
         }
         logger.log(Level.INFO, "[GET SALES SUCCESS] Retrieved product sales data for store: {0}", storeName);
         return new Response(Response.Status.SUCCESS, "Product sales data retrieved.", salesData);
     }

    public synchronized Map<String, Double> getSalesByProductCategory() {
        Map<String, Double> salesByProductCategory = new HashMap<>();
        for (Store store : stores.values()) {
            for (Product product : store.getProducts()) {
                if (product != null) { // Έλεγχος για null product
                    String productCategory = product.getProductType(); // Υποθέτουμε ότι το ProductType είναι η κατηγορία προϊόντος
                    // Οι πωλήσεις ενός προϊόντος είναι product.getTotalSold() * product.getPrice()
                    double productRevenue = (double) product.getTotalSold() * product.getPrice();
                    salesByProductCategory.put(productCategory,
                            salesByProductCategory.getOrDefault(productCategory, 0.0) + productRevenue);
                }
            }
        }
        logger.info("Worker calculated sales by product category: " + salesByProductCategory.size() + " categories found.");
        return salesByProductCategory;
    }

    public synchronized Map<String, Double> getSalesByFoodCategory() {
        Map<String, Double> salesByFoodCategory = new HashMap<>();
        for (Store store : stores.values()) {
            String foodCategory = store.getFoodCategory();
            double storeRevenue = store.getTotalRevenue(); // Το συνολικό έσοδο του καταστήματος
            salesByFoodCategory.put(foodCategory,
                    salesByFoodCategory.getOrDefault(foodCategory, 0.0) + storeRevenue);
        }
        logger.info("Worker calculated sales by food category: " + salesByFoodCategory.size() + " categories found.");
        return salesByFoodCategory;
    }
}