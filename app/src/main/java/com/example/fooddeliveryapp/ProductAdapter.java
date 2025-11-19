package com.example.fooddeliveryapp;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import java.util.List;
import java.util.Locale;
import dto.Product;

public class ProductAdapter extends RecyclerView.Adapter<ProductAdapter.ProductViewHolder> {

    private final Context context;
    private final List<Product> productList;
    private OnProductInteractionListener listener; // Νέο Interface Listener

    public interface OnProductInteractionListener {
        void onProductClicked(Product product);
    }

    public ProductAdapter(Context context, List<Product> productList, OnProductInteractionListener listener) {
        this.context = context;
        this.productList = productList;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ProductViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context).inflate(R.layout.list_item_product, parent, false);
        return new ProductViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ProductViewHolder holder, int position) {
        Product product = productList.get(position);

        holder.productNameTextView.setText(product.getProductName());
        holder.productTypeTextView.setText(product.getProductType());
        holder.productPriceTextView.setText(String.format(Locale.getDefault(), "€%.2f", product.getPrice()));

        if (product.isAvailable() && product.getAvailableAmount() > 0) {
            holder.productAvailabilityTextView.setText(String.format(Locale.getDefault(), "Διαθέσιμο: %d", product.getAvailableAmount()));
            holder.productAvailabilityTextView.setTextColor(context.getResources().getColor(android.R.color.holo_green_dark));
        } else {
            holder.productAvailabilityTextView.setText("Μη Διαθέσιμο");
            holder.productAvailabilityTextView.setTextColor(context.getResources().getColor(android.R.color.holo_red_dark));
            holder.itemView.setAlpha(0.6f);
            holder.itemView.setClickable(false);
        }

        // Θέσε το clickable true μόνο αν είναι διαθέσιμο
        if (product.isAvailable() && product.getAvailableAmount() > 0) {
            holder.itemView.setAlpha(1.0f);
            holder.itemView.setClickable(true);
            holder.itemView.setOnClickListener(v -> {
                if (listener != null) {
                    listener.onProductClicked(product);
                }
            });
        } else {
            holder.itemView.setOnClickListener(null);
        }
    }

    @Override
    public int getItemCount() {
        return productList != null ? productList.size() : 0;
    }

    static class ProductViewHolder extends RecyclerView.ViewHolder {
        TextView productNameTextView;
        TextView productTypeTextView;
        TextView productPriceTextView;
        TextView productAvailabilityTextView;

        public ProductViewHolder(@NonNull View itemView) {
            super(itemView);
            productNameTextView = itemView.findViewById(R.id.product_name_textview);
            productTypeTextView = itemView.findViewById(R.id.product_type_textview);
            productPriceTextView = itemView.findViewById(R.id.product_price_textview);
            productAvailabilityTextView = itemView.findViewById(R.id.product_availability_textview);
        }
    }
}