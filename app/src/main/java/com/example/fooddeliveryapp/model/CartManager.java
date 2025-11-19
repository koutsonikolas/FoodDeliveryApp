package com.example.fooddeliveryapp.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import dto.Product;

public class CartManager {
    private static CartManager instance;
    private List<CartItem> cartItems;
    private String currentStoreName;

    private CartManager() {
        cartItems = new ArrayList<>();
    }

    public static synchronized CartManager getInstance() {
        if (instance == null) {
            instance = new CartManager();
        }
        return instance;
    }


    public void setCurrentStore(String storeName) {
        if (this.currentStoreName == null || !this.currentStoreName.equals(storeName)) {
            clearCart();
            this.currentStoreName = storeName;
        }
    }

    public String getCurrentStoreName() {
        return currentStoreName;
    }

    public void addItem(Product product, int quantity) {
        if (product == null || quantity <= 0) {
            return;
        }

        for (CartItem item : cartItems) {
            if (item.getProduct().getProductName().equals(product.getProductName())) {

                item.setQuantity(quantity);
                return;
            }
        }
        cartItems.add(new CartItem(product, quantity));
    }

    public void updateItemQuantity(String productName, int newQuantity) {
        for (CartItem item : cartItems) {
            if (item.getProduct().getProductName().equals(productName)) {
                if (newQuantity > 0) {
                    item.setQuantity(newQuantity);
                } else {
                    cartItems.remove(item);
                }
                return;
            }
        }
    }

    public void removeItem(String productName) {
        cartItems.removeIf(item -> item.getProduct().getProductName().equals(productName));
    }

    public List<CartItem> getCartItems() {
        return new ArrayList<>(cartItems);
    }

    public int getItemCount() {
        int count = 0;
        for (CartItem item : cartItems) {
            count += item.getQuantity();
        }
        return count;
    }

    public int getUniqueProductCount() {
        return cartItems.size();
    }


    public double getTotalPrice() {
        double total = 0;
        for (CartItem item : cartItems) {
            total += item.getTotalPrice();
        }
        return total;
    }

    public String getFormattedTotalPrice() {
        return String.format(Locale.getDefault(), "€%.2f", getTotalPrice());
    }

    public void clearCart() {
        cartItems.clear();
    }

    public int getQuantityForProduct(String productName) {
        for (CartItem item : cartItems) {
            if (item.getProduct().getProductName().equals(productName)) {
                return item.getQuantity();
            }
        }
        return 0;
    }
}