package com.example.fooddeliveryapp;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.fooddeliveryapp.model.CartItem;
import com.example.fooddeliveryapp.model.CartManager;
import com.example.fooddeliveryapp.network.NetworkManager;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import dto.PurchaseRequest;
import dto.Response;
public class CartActivity extends AppCompatActivity implements CartAdapter.CartInteractionListener {

    private static final String TAG = "CartActivity";


    private static final String MASTER_HOST = "10.0.2.2";
    private static final int MASTER_PORT = 5001;

    private RecyclerView cartRecyclerView;
    private CartAdapter cartAdapter;
    private TextView textViewTotalPrice;
    private Button buttonCompleteOrder;
    private TextView textViewEmptyCart;

    private CartManager cartManager;
    private NetworkManager networkManager;
    private ExecutorService executorService;
    private Handler mainThreadHandler;


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_cart);

        Toolbar toolbar = findViewById(R.id.toolbar_cart);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("Your Cart");
            if (CartManager.getInstance().getCurrentStoreName() != null &&
                    !CartManager.getInstance().getCurrentStoreName().isEmpty()) {
                getSupportActionBar().setSubtitle("From: " + CartManager.getInstance().getCurrentStoreName());
            }
        }

        cartManager = CartManager.getInstance();
        networkManager = new NetworkManager();
        executorService = Executors.newSingleThreadExecutor();
        mainThreadHandler = new Handler(Looper.getMainLooper());

        cartRecyclerView = findViewById(R.id.cart_recycler_view);
        textViewTotalPrice = findViewById(R.id.textview_total_price);
        buttonCompleteOrder = findViewById(R.id.button_complete_order);
        textViewEmptyCart = findViewById(R.id.textview_empty_cart);

        cartRecyclerView.setLayoutManager(new LinearLayoutManager(this));
        cartAdapter = new CartAdapter(this, cartManager.getCartItems(), cartManager, this);
        cartRecyclerView.setAdapter(cartAdapter);

        buttonCompleteOrder.setOnClickListener(v -> {
            if (cartManager.getCartItems().isEmpty()) {
                Toast.makeText(this, "Your cart is empty!", Toast.LENGTH_SHORT).show();
                return;
            }
            confirmAndCompleteOrder();
        });

        updateCartUI();
    }

    private void confirmAndCompleteOrder() {
        new AlertDialog.Builder(this)
                .setTitle("Confirm Order")
                .setMessage("Are you sure you want to place this order for " + cartManager.getFormattedTotalPrice() + "?")
                .setPositiveButton("Yes, Place Order", (dialog, which) -> proceedToCompleteOrder())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void proceedToCompleteOrder() {
        List<CartItem> itemsToPurchase = cartManager.getCartItems();
        if (itemsToPurchase.isEmpty()) {
            Toast.makeText(this, "Cannot complete order, your cart is empty.", Toast.LENGTH_SHORT).show();
            return;
        }

        String storeName = cartManager.getCurrentStoreName();
        if (storeName == null || storeName.isEmpty()) {
            Toast.makeText(this, "Error: Store information is missing for this order.", Toast.LENGTH_LONG).show();
            return;
        }

        Map<String, Integer> productsMap = new HashMap<>();
        for (CartItem item : itemsToPurchase) {
            if (item.getProduct() != null) {
                productsMap.put(item.getProduct().getProductName(), item.getQuantity());
            } else {
                Log.e(TAG, "A product in cart was null. Skipping item: " + item.toString());
                Toast.makeText(this, "Error: Invalid item in cart. Please try removing it.", Toast.LENGTH_LONG).show();
                return;
            }
        }

        PurchaseRequest purchaseRequest = new PurchaseRequest(storeName, productsMap);

        Toast.makeText(this, "Placing your order...", Toast.LENGTH_SHORT).show();
        buttonCompleteOrder.setEnabled(false);

        executorService.execute(() -> {
            if (!networkManager.isConnected()) {
                Log.d(TAG, "NetworkManager not connected, attempting to connect before purchase.");
                if (!networkManager.connect(MASTER_HOST, MASTER_PORT)) {
                    mainThreadHandler.post(() -> {
                        Toast.makeText(CartActivity.this, "Failed to connect to server. Cannot place order.", Toast.LENGTH_LONG).show();
                        buttonCompleteOrder.setEnabled(true);
                    });
                    return;
                }
                Log.d(TAG, "Connected successfully before purchase.");
            }

            Response serverResponse = networkManager.sendPurchaseRequest(purchaseRequest);

            mainThreadHandler.post(() -> {
                buttonCompleteOrder.setEnabled(true);
                if (serverResponse != null && serverResponse.getStatus() == Response.Status.SUCCESS) {
                    Toast.makeText(CartActivity.this, "Order placed successfully!", Toast.LENGTH_LONG).show();
                    cartManager.clearCart();
                    cartAdapter.refreshCartItemsAndUpdateUI();

                } else {
                    String errorMessage = "Failed to place order.";
                    if (serverResponse != null && serverResponse.getMessage() != null) {
                        errorMessage += " Server: " + serverResponse.getMessage();
                    } else if (serverResponse == null){
                        errorMessage += " No response from server.";
                    }
                    Toast.makeText(CartActivity.this, errorMessage, Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    @Override
    public void onCartUpdated() {
        updateCartUI();
    }

    @Override
    public void onItemRemoved(String productName) {
        Toast.makeText(this, productName + " removed from cart.", Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onMaxStockReached(String productName) {
        Toast.makeText(this, "Max available stock reached for " + productName, Toast.LENGTH_SHORT).show();
    }

    private void updateCartUI() {
        textViewTotalPrice.setText(cartManager.getFormattedTotalPrice());
        if (cartManager.getCartItems().isEmpty()) {
            textViewEmptyCart.setVisibility(View.VISIBLE);
            cartRecyclerView.setVisibility(View.GONE);
            buttonCompleteOrder.setEnabled(false);
        } else {
            textViewEmptyCart.setVisibility(View.GONE);
            cartRecyclerView.setVisibility(View.VISIBLE);
            buttonCompleteOrder.setEnabled(true);
        }
    }

    @Override
    public boolean onSupportNavigateUp() {
        onBackPressed();
        return true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (cartAdapter != null) {
            cartAdapter.refreshCartItemsAndUpdateUI();
        }
        if (getSupportActionBar() != null &&
                CartManager.getInstance().getCurrentStoreName() != null &&
                !CartManager.getInstance().getCurrentStoreName().isEmpty()) {
            getSupportActionBar().setSubtitle("From: " + CartManager.getInstance().getCurrentStoreName());
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (executorService != null && !executorService.isShutdown()) {
            executorService.shutdown();
        }
    }
}