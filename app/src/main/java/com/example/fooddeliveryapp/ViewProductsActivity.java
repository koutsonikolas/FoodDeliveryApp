package com.example.fooddeliveryapp;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import androidx.annotation.NonNull;
import com.example.fooddeliveryapp.model.CartManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import dto.Product;
import dto.Store;

public class ViewProductsActivity extends AppCompatActivity implements ProductAdapter.OnProductInteractionListener {

    public static final String EXTRA_STORE = "com.example.fooddeliveryapp.STORE";

    private RecyclerView productsRecyclerView;
    private ProductAdapter productAdapter;
    private Store currentStore;
    private CartManager cartManager;

    private int currentQuantityInDialog = 1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_view_products);

        cartManager = CartManager.getInstance();

        Toolbar toolbar = findViewById(R.id.toolbar_view_products);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setDisplayShowTitleEnabled(false);
        }

        productsRecyclerView = findViewById(R.id.products_recycler_view);
        productsRecyclerView.setLayoutManager(new LinearLayoutManager(this));

        Intent intent = getIntent();
        if (intent != null && intent.hasExtra(EXTRA_STORE)) {
            currentStore = (Store) intent.getSerializableExtra(EXTRA_STORE);
            if (currentStore != null) {
                if (getSupportActionBar() != null) {
                    getSupportActionBar().setTitle(currentStore.getStoreName());
                }
                cartManager.setCurrentStore(currentStore.getStoreName());
                displayProducts(currentStore.getProducts());
            } else {
                handleError("Error: Store not found");
            }
        } else {
            handleError("Error: Store data missing");
        }
    }

    private void handleError(String message) {
        if (getSupportActionBar() != null) {
            getSupportActionBar().setTitle(message);
        }
        displayProducts(new ArrayList<>());
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private void displayProducts(List<Product> products) {
        if (products == null) {
            products = new ArrayList<>();
        }
        productAdapter = new ProductAdapter(this, products, this);
        productsRecyclerView.setAdapter(productAdapter);

        TextView emptyView = findViewById(R.id.empty_products_textview);
        if (products.isEmpty()){
            emptyView.setVisibility(View.VISIBLE);
            productsRecyclerView.setVisibility(View.GONE);
        } else {
            emptyView.setVisibility(View.GONE);
            productsRecyclerView.setVisibility(View.VISIBLE);
        }
    }

    @Override
    public boolean onSupportNavigateUp() {
        onBackPressed();
        return true;
    }

    @Override
    public void onProductClicked(Product product) {
        showQuantityDialog(product);
    }
    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.view_products_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == R.id.action_view_cart) {
            Intent intent = new Intent(this, CartActivity.class);
            startActivity(intent);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void showQuantityDialog(final Product product) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        LayoutInflater inflater = this.getLayoutInflater();
        View dialogView = inflater.inflate(R.layout.dialog_select_quantity, null);
        builder.setView(dialogView);

        final TextView productNameTextView = dialogView.findViewById(R.id.dialog_product_name);
        final TextView productPriceTextView = dialogView.findViewById(R.id.dialog_product_price);
        final TextView quantityTextView = dialogView.findViewById(R.id.textview_quantity);
        final ImageButton decreaseButton = dialogView.findViewById(R.id.button_decrease_quantity);
        final ImageButton increaseButton = dialogView.findViewById(R.id.button_increase_quantity);
        final Button addToCartButton = dialogView.findViewById(R.id.button_add_to_cart_dialog);
        final TextView availableStockTextView = dialogView.findViewById(R.id.dialog_available_stock);

        productNameTextView.setText(product.getProductName());
        productPriceTextView.setText(String.format(Locale.getDefault(), "Price: €%.2f each", product.getPrice()));
        availableStockTextView.setText(String.format(Locale.getDefault(), "Available: %d", product.getAvailableAmount()));

        currentQuantityInDialog = cartManager.getQuantityForProduct(product.getProductName());
        if (currentQuantityInDialog == 0) {
            currentQuantityInDialog = 1;
        }
        if (currentQuantityInDialog > product.getAvailableAmount() && product.getAvailableAmount() > 0) {
            currentQuantityInDialog = product.getAvailableAmount();
        } else if (product.getAvailableAmount() == 0) {
            currentQuantityInDialog = 0;
        }
        quantityTextView.setText(String.valueOf(currentQuantityInDialog));


        final AlertDialog dialog = builder.create();

        decreaseButton.setOnClickListener(v -> {
            if (currentQuantityInDialog > 1) {
                currentQuantityInDialog--;
                quantityTextView.setText(String.valueOf(currentQuantityInDialog));
            }
        });

        increaseButton.setOnClickListener(v -> {
            if (currentQuantityInDialog < product.getAvailableAmount()) {
                currentQuantityInDialog++;
                quantityTextView.setText(String.valueOf(currentQuantityInDialog));
            } else {
                Toast.makeText(ViewProductsActivity.this, "Max available stock reached!", Toast.LENGTH_SHORT).show();
            }
        });

        if (product.getAvailableAmount() == 0) {
            decreaseButton.setEnabled(false);
            increaseButton.setEnabled(false);
            addToCartButton.setEnabled(false);
            addToCartButton.setText("Out of Stock");
            quantityTextView.setText("0");
        } else {
            decreaseButton.setEnabled(true);
            increaseButton.setEnabled(true);
            addToCartButton.setEnabled(true);
            addToCartButton.setText(String.format(Locale.getDefault(),"Add %d to Cart (€%.2f)", currentQuantityInDialog, product.getPrice() * currentQuantityInDialog));
            Runnable updateButtonTextRunnable = () -> {
                addToCartButton.setText(String.format(Locale.getDefault(),"Add %d to Cart (€%.2f)", currentQuantityInDialog, product.getPrice() * currentQuantityInDialog));
            };
            quantityTextView.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {updateButtonTextRunnable.run();}
                @Override public void afterTextChanged(android.text.Editable s) {}
            });
            updateButtonTextRunnable.run();
        }


        addToCartButton.setOnClickListener(v -> {
            if (currentQuantityInDialog > 0 && currentQuantityInDialog <= product.getAvailableAmount()) {
                cartManager.addItem(product, currentQuantityInDialog);
                Toast.makeText(ViewProductsActivity.this, product.getProductName() + " added to cart (Qty: " + currentQuantityInDialog + ")", Toast.LENGTH_SHORT).show();
                dialog.dismiss();
            } else if (currentQuantityInDialog > product.getAvailableAmount()){
                Toast.makeText(ViewProductsActivity.this, "Not enough stock available.", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(ViewProductsActivity.this, "Please select a quantity.", Toast.LENGTH_SHORT).show();
            }
        });

        dialog.show();
    }
}