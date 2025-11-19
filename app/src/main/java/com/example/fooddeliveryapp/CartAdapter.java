package com.example.fooddeliveryapp;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.fooddeliveryapp.model.CartItem;
import com.example.fooddeliveryapp.model.CartManager;
import java.util.List;
import java.util.Locale;

public class CartAdapter extends RecyclerView.Adapter<CartAdapter.CartViewHolder> {

    private final Context context;
    private List<CartItem> cartItemList;
    private final CartManager cartManager;
    private final CartInteractionListener listener;

    public interface CartInteractionListener {
        void onCartUpdated();
        void onItemRemoved(String productName);
        void onMaxStockReached(String productName);
    }

    public CartAdapter(Context context, List<CartItem> cartItemList, CartManager cartManager, CartInteractionListener listener) {
        this.context = context;
        this.cartItemList = cartItemList;
        this.cartManager = cartManager;
        this.listener = listener;
    }

    @NonNull
    @Override
    public CartViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context).inflate(R.layout.list_item_cart_product, parent, false);
        return new CartViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull CartViewHolder holder, int position) {
        if (position < 0 || position >= cartItemList.size()) {
            return;
        }

        CartItem cartItem = cartItemList.get(position);

        if (cartItem.getProduct() == null) {
            holder.productNameTextView.setText("Error: Product data missing");
            holder.productPriceUnitTextView.setText("");
            holder.quantityTextView.setText("");
            holder.subtotalTextView.setText("");
            holder.decreaseQuantityButton.setEnabled(false);
            holder.increaseQuantityButton.setEnabled(false);
            holder.removeItemButton.setEnabled(false);
            return;
        }

        holder.productNameTextView.setText(cartItem.getProduct().getProductName());
        holder.productPriceUnitTextView.setText(String.format(Locale.getDefault(), "€%.2f each", cartItem.getProduct().getPrice()));
        holder.quantityTextView.setText(String.valueOf(cartItem.getQuantity()));
        holder.subtotalTextView.setText(String.format(Locale.getDefault(), "Subtotal: €%.2f", cartItem.getTotalPrice()));

        // Decrease quantity
        holder.decreaseQuantityButton.setOnClickListener(v -> {
            int currentPosition = holder.getAdapterPosition();
            if (currentPosition == RecyclerView.NO_POSITION) return;

            CartItem currentItem = cartItemList.get(currentPosition);
            int currentQuantity = currentItem.getQuantity();

            if (currentQuantity > 1) {
                cartManager.updateItemQuantity(currentItem.getProduct().getProductName(), currentQuantity - 1);

                refreshCartItemsAndUpdateUI();
            } else {
                String productName = currentItem.getProduct().getProductName();
                cartManager.removeItem(productName);
                listener.onItemRemoved(productName);
                refreshCartItemsAndUpdateUI();
            }
        });

        // Increase quantity
        holder.increaseQuantityButton.setOnClickListener(v -> {
            int currentPosition = holder.getAdapterPosition();
            if (currentPosition == RecyclerView.NO_POSITION) return;

            CartItem currentItem = cartItemList.get(currentPosition);
            int currentQuantity = currentItem.getQuantity();

            if (currentQuantity < currentItem.getProduct().getAvailableAmount()) {
                cartManager.updateItemQuantity(currentItem.getProduct().getProductName(), currentQuantity + 1);
                refreshCartItemsAndUpdateUI();
            } else {
                listener.onMaxStockReached(currentItem.getProduct().getProductName());
            }
        });

        // Remove item button
        holder.removeItemButton.setOnClickListener(v -> {
            int currentPosition = holder.getAdapterPosition();
            if (currentPosition == RecyclerView.NO_POSITION) return;

            CartItem currentItem = cartItemList.get(currentPosition);
            String productName = currentItem.getProduct().getProductName();
            cartManager.removeItem(productName);
            listener.onItemRemoved(productName);
            refreshCartItemsAndUpdateUI();
        });
    }

    public void refreshCartItemsAndUpdateUI() {
        this.cartItemList = cartManager.getCartItems();
        notifyDataSetChanged();
        if (listener != null) {
            listener.onCartUpdated();
        }
    }


    @Override
    public int getItemCount() {
        return cartItemList != null ? cartItemList.size() : 0;
    }

    static class CartViewHolder extends RecyclerView.ViewHolder {
        TextView productNameTextView, productPriceUnitTextView, quantityTextView, subtotalTextView;
        ImageButton decreaseQuantityButton, increaseQuantityButton, removeItemButton;

        public CartViewHolder(@NonNull View itemView) {
            super(itemView);
            productNameTextView = itemView.findViewById(R.id.cart_item_product_name);
            productPriceUnitTextView = itemView.findViewById(R.id.cart_item_product_price_unit);
            quantityTextView = itemView.findViewById(R.id.cart_item_quantity);
            subtotalTextView = itemView.findViewById(R.id.cart_item_subtotal);
            decreaseQuantityButton = itemView.findViewById(R.id.cart_item_decrease_quantity);
            increaseQuantityButton = itemView.findViewById(R.id.cart_item_increase_quantity);
            removeItemButton = itemView.findViewById(R.id.cart_item_remove_button);
        }
    }
}