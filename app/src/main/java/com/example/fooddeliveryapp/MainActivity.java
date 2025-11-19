package com.example.fooddeliveryapp;

import android.Manifest;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.RatingBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBarDrawerToggle;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.app.ActivityCompat;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.fooddeliveryapp.network.NetworkManager;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.navigation.NavigationView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import dto.FilterCriteria;
import dto.RateStoreRequest;
import dto.Response;
import dto.Store;

public class MainActivity extends AppCompatActivity
        implements NavigationView.OnNavigationItemSelectedListener, OnStoreClickListener {

    private static final String TAG = "MainActivity";
    private static final String MASTER_HOST = "10.0.2.2";
    private static final int MASTER_PORT = 5001;
    private static final double DEFAULT_SEARCH_RADIUS_KM = 5.0;

    private static final int LOCATION_PERMISSION_REQUEST_CODE = 1;

    private NetworkManager networkManager;
    private ExecutorService executorService;
    private Handler mainThreadHandler;

    private FusedLocationProviderClient fusedLocationClient;
    private LocationCallback locationCallback;
    private Location lastKnownLocation;

    private DrawerLayout drawerLayout;
    private ActionBarDrawerToggle drawerToggle;
    private Toolbar toolbar;
    private NavigationView navigationView;

    private ChipGroup chipGroupFilterFoodCategories;
    private RatingBar ratingBarFilterMinStars;
    private ChipGroup chipGroupFilterPriceCategories;
    private Button buttonApplyFilters;

    private RecyclerView recyclerViewStores;
    private TextView textViewStatus;
    private StoreAdapter storeAdapter;
    private List<Store> storeList = new ArrayList<>();

    private boolean initialSearchPendingAfterPermission = false;
    private boolean filteredSearchPendingAfterPermission = false;
    private boolean mIsRequestingLocationForInitialSearch = true;


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("Nearby Stores");
        }

        drawerLayout = findViewById(R.id.drawer_layout);
        drawerToggle = new ActionBarDrawerToggle(this, drawerLayout, toolbar,
                R.string.navigation_drawer_open, R.string.navigation_drawer_close);
        drawerLayout.addDrawerListener(drawerToggle);
        drawerToggle.syncState();

        navigationView = findViewById(R.id.nav_view_filters);
        navigationView.setNavigationItemSelectedListener(this);

        chipGroupFilterFoodCategories = navigationView.findViewById(R.id.chipGroupFilterFoodCategories);
        ratingBarFilterMinStars = navigationView.findViewById(R.id.ratingBarFilterMinStars);
        chipGroupFilterPriceCategories = navigationView.findViewById(R.id.chipGroupFilterPriceCategories);
        buttonApplyFilters = navigationView.findViewById(R.id.buttonApplyFilters);

        recyclerViewStores = findViewById(R.id.recyclerViewStores);
        textViewStatus = findViewById(R.id.textViewStatus);

        recyclerViewStores.setLayoutManager(new LinearLayoutManager(this));
        storeAdapter = new StoreAdapter(storeList, this);
        recyclerViewStores.setAdapter(storeAdapter);

        networkManager = new NetworkManager();
        executorService = Executors.newSingleThreadExecutor();
        mainThreadHandler = new Handler(Looper.getMainLooper());

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);
        createLocationCallback();

        buttonApplyFilters.setOnClickListener(v -> {
            drawerLayout.closeDrawer(GravityCompat.START);
            requestLocationAndPerformSearch(false);
        });

        initiateAutomaticConnectionAndSearch();
    }

    private void createLocationCallback() {
        locationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult locationResult) {
                if (fusedLocationClient != null && locationCallback != null) {
                    fusedLocationClient.removeLocationUpdates(locationCallback);
                    Log.d(TAG, "Location updates stopped after receiving result.");
                }

                Location location = locationResult.getLastLocation();
                if (location != null) {
                    lastKnownLocation = location;
                    Log.i(TAG, "Location acquired via callback: Lat: " + location.getLatitude() + ", Lon: " + location.getLongitude() + ", Accuracy: " + location.getAccuracy());

                    FilterCriteria criteria = mIsRequestingLocationForInitialSearch ?
                            createInitialFilterCriteria(location) :
                            createFilterCriteriaFromDrawer(location);
                    performSearchRequest(criteria);
                } else {
                    Log.w(TAG, "LocationCallback: onLocationResult received null location or empty list.");
                    textViewStatus.setText("Unable to get current location (callback error). Ensure location services are ON.");
                    showToast("Could not get current location (callback error).");
                }
            }
        };
    }

    private void initiateAutomaticConnectionAndSearch() {
        textViewStatus.setText("Connecting to server...");
        textViewStatus.setVisibility(View.VISIBLE);
        recyclerViewStores.setVisibility(View.GONE);

        executorService.execute(() -> {
            boolean connected = networkManager.connect(MASTER_HOST, MASTER_PORT);
            mainThreadHandler.post(() -> {
                if (connected) {
                    showToast("Connected to server!");
                    Log.i(TAG, "Successfully connected to Master on port " + MASTER_PORT);
                    textViewStatus.setText("Getting your location...");
                    requestLocationAndPerformSearch(true);
                } else {
                    showToast("Failed to connect to server.");
                    Log.e(TAG, "Failed to connect to Master on port " + MASTER_PORT);
                    textViewStatus.setText("Connection failed. Please restart or check network.");
                }
            });
        });
    }

    private void requestLocationAndPerformSearch(boolean isInitialSearch) {
        if (!networkManager.isConnected()) {
            showToast("Not connected. Attempting to reconnect...");
            initiateAutomaticConnectionAndSearch();
            return;
        }

        this.mIsRequestingLocationForInitialSearch = isInitialSearch;

        textViewStatus.setText(isInitialSearch ? "Getting location for nearby stores..." : "Getting location for filtered search...");
        textViewStatus.setVisibility(View.VISIBLE);
        recyclerViewStores.setVisibility(View.GONE);

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
                ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {

            Log.d(TAG, "Location permission not granted. Requesting permissions.");
            if(isInitialSearch) initialSearchPendingAfterPermission = true; else filteredSearchPendingAfterPermission = true;

            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION},
                    LOCATION_PERMISSION_REQUEST_CODE);
        } else {
            Log.d(TAG, "Location permission already granted. Fetching location.");
            fetchLocationAndProceedWithSearch();

        }
    }


    private void fetchLocationAndProceedWithSearch() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED && ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "fetchLocationAndProceedWithSearch called without permissions! This should not happen.");
            textViewStatus.setText("Location permission error.");
            return;
        }

        Log.d(TAG, "Requesting location updates for " + (mIsRequestingLocationForInitialSearch ? "initial" : "filtered") + " search.");

        LocationRequest locationRequest = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5000)
                .setMinUpdateIntervalMillis(2000)
                .setMaxUpdates(1)
                .build();

        if (locationCallback == null) {
            createLocationCallback();
        }

        fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, Looper.getMainLooper())
                .addOnSuccessListener(this, aVoid -> Log.d(TAG, "Successfully requested location updates."))
                .addOnFailureListener(this, e -> {
                    Log.e(TAG, "Failed to request location updates.", e);
                    textViewStatus.setText("Error requesting location. Ensure GPS is ON.");
                    showToast("Error requesting location: " + e.getMessage());
                    initialSearchPendingAfterPermission = false;
                    filteredSearchPendingAfterPermission = false;
                });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == LOCATION_PERMISSION_REQUEST_CODE) {
            boolean fineLocationGranted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            boolean coarseLocationGranted = grantResults.length > 1 && grantResults[1] == PackageManager.PERMISSION_GRANTED;

            if (fineLocationGranted || coarseLocationGranted) {
                showToast("Location permission granted.");
                Log.d(TAG, "Location permission granted by user.");
                if (initialSearchPendingAfterPermission) {
                    this.mIsRequestingLocationForInitialSearch = true;
                    fetchLocationAndProceedWithSearch();
                } else if (filteredSearchPendingAfterPermission) {
                    this.mIsRequestingLocationForInitialSearch = false;
                    fetchLocationAndProceedWithSearch();
                } else {
                    Log.w(TAG, "Permissions granted, but no specific search type was pending. Performing initial search.");
                    this.mIsRequestingLocationForInitialSearch = true;
                    fetchLocationAndProceedWithSearch();
                }
            } else {
                showToast("Location permission denied.");
                Log.w(TAG, "Location permission denied by user.");
                textViewStatus.setText("Location permission is required to find nearby stores.");
            }
            initialSearchPendingAfterPermission = false;
            filteredSearchPendingAfterPermission = false;
        }
    }

    private FilterCriteria createInitialFilterCriteria(Location location) {
        if (location == null) {
            Log.e(TAG, "createInitialFilterCriteria called with null location!");
            return null;
        }
        FilterCriteria criteria = new FilterCriteria(location.getLatitude(), location.getLongitude());
        criteria.setRadiusKm(DEFAULT_SEARCH_RADIUS_KM);
        Log.d(TAG, "Created initial filter criteria: " + criteria.toString());
        return criteria;
    }

    private FilterCriteria createFilterCriteriaFromDrawer(Location location) {
        if (location == null) {
            Log.e(TAG, "createFilterCriteriaFromDrawer called with null location!");
            return null;
        }
        FilterCriteria criteria = new FilterCriteria(location.getLatitude(), location.getLongitude());

        criteria.setRadiusKm(DEFAULT_SEARCH_RADIUS_KM);

        List<String> selectedFoodCategories = new ArrayList<>();
        for (int id : chipGroupFilterFoodCategories.getCheckedChipIds()) {
            Chip chip = chipGroupFilterFoodCategories.findViewById(id);
            if (chip != null) selectedFoodCategories.add(chip.getText().toString());
        }
        if (!selectedFoodCategories.isEmpty()) criteria.setFoodCategories(selectedFoodCategories);
        else criteria.setFoodCategories(null);

        int minStars = (int) ratingBarFilterMinStars.getRating();
        if (minStars > 0) criteria.setMinStars(minStars);
        else criteria.setMinStars(0);

        List<String> selectedPriceCategories = new ArrayList<>();
        for (int id : chipGroupFilterPriceCategories.getCheckedChipIds()) {
            Chip chip = chipGroupFilterPriceCategories.findViewById(id);
            if (chip != null) selectedPriceCategories.add(chip.getText().toString());
        }
        if (!selectedPriceCategories.isEmpty()) criteria.setPriceCategories(selectedPriceCategories);
        else criteria.setPriceCategories(null);

        Log.d(TAG, "Created filter criteria from drawer: " + criteria.toString());
        return criteria;
    }

    private void performSearchRequest(FilterCriteria criteria) {
        if (!networkManager.isConnected()) {
            showToast("Not connected to server.");
            textViewStatus.setText("Not connected. Please restart.");
            initiateAutomaticConnectionAndSearch();
            return;
        }
        if (criteria == null){
            showToast("Filter criteria are missing (likely location issue).");
            textViewStatus.setText("Could not define search criteria (location missing?).");
            Log.e(TAG, "performSearchRequest called with null criteria.");
            return;
        }

        Log.d(TAG, "Sending search request to server with criteria: " + criteria.toString());
        textViewStatus.setText("Searching for stores...");
        textViewStatus.setVisibility(View.VISIBLE);
        recyclerViewStores.setVisibility(View.GONE);

        executorService.execute(() -> {
            Response response = networkManager.sendSearchRequest(criteria);
            mainThreadHandler.post(() -> {
                storeList.clear();
                if (response != null && response.getStatus() == Response.Status.SUCCESS) {
                    Object data = response.getData();
                    if (data instanceof List) {
                        List<?> rawList = (List<?>) data;
                        if (rawList.isEmpty()) {
                            Log.i(TAG, "Search successful. Received 0 stores (empty list).");
                        }
                        for (Object item : rawList) {
                            if (item instanceof Store) {
                                storeList.add((Store) item);
                            } else {
                                Log.w(TAG, "Received item in list is not a Store: " + (item != null ? item.getClass().getName() : "null"));
                            }
                        }
                        Log.i(TAG, "Search successful. Parsed " + storeList.size() + " stores from response.");
                    } else {
                        Log.w(TAG, "Search successful but data is not a List or is null. Data: " + (data != null ? data.getClass().getName() : "null"));
                    }

                    if (storeList.isEmpty()) {
                        textViewStatus.setText("No stores found matching your criteria.");
                        textViewStatus.setVisibility(View.VISIBLE);
                        recyclerViewStores.setVisibility(View.GONE);
                        showToast("No stores found.");
                    } else {
                        textViewStatus.setVisibility(View.GONE);
                        recyclerViewStores.setVisibility(View.VISIBLE);
                        showToast(storeList.size() + " stores found.");
                    }
                } else {
                    String errorMsg = "Search request failed or server returned an error.";
                    if (response != null && response.getMessage() != null) {
                        errorMsg += " Server: " + response.getMessage();
                    } else if (response == null && networkManager.isConnected()) {
                        errorMsg = "Server did not respond or response was unreadable during search.";
                    } else if(response == null && !networkManager.isConnected()){
                        errorMsg = "Network error or connection lost during search.";
                    }
                    textViewStatus.setText(errorMsg);
                    textViewStatus.setVisibility(View.VISIBLE);
                    recyclerViewStores.setVisibility(View.GONE);
                    showToast(errorMsg);
                    Log.e(TAG, "Search failed. Response: " + (response != null ? response.toString() : "null response"));
                }
                storeAdapter.notifyDataSetChanged();
            });
        });
    }

    @Override
    public void onStoreClicked(Store store) {
        Log.d(TAG, "Store clicked: " + store.getStoreName());
        showStoreOptionsDialog(store);
    }

    private void showStoreOptionsDialog(Store store) {
        final CharSequence[] items = {"Rate Store", "View Products", "Cancel"};
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(store.getStoreName());
        builder.setItems(items, (dialog, item) -> {
            if (items[item].equals("Rate Store")) {
                showRateStoreDialog(store);
            } else if (items[item].equals("View Products")) {
                Intent intent = new Intent(MainActivity.this, ViewProductsActivity.class);

                intent.putExtra(ViewProductsActivity.EXTRA_STORE, store);
                startActivity(intent);
            } else if (items[item].equals("Cancel")) {
                dialog.dismiss();
            }
        });
        builder.show();
    }

    private void showRateStoreDialog(Store store) {
        AlertDialog.Builder dialogBuilder = new AlertDialog.Builder(this);
        LayoutInflater inflater = this.getLayoutInflater();
        View dialogView = inflater.inflate(R.layout.dialog_rate_store, null);
        dialogBuilder.setView(dialogView);

        final RatingBar ratingBarDialog = dialogView.findViewById(R.id.dialogRatingBar);
        final TextView textViewStoreToRate = dialogView.findViewById(R.id.dialogTextViewStoreName);
        if (textViewStoreToRate != null) {
            textViewStoreToRate.setText("Rate: " + store.getStoreName());
        }

        dialogBuilder.setTitle("Submit Rating for " + store.getStoreName());
        dialogBuilder.setPositiveButton("Submit", (dialog, whichButton) -> {
            int rating = (int) ratingBarDialog.getRating();
            if (rating >= 1 && rating <= 5) {
                performRateStoreRequest(store.getStoreName(), rating);
            } else {
                showToast("Please select a rating between 1 and 5 stars.");
            }
        });
        dialogBuilder.setNegativeButton("Cancel", (dialog, whichButton) -> dialog.dismiss());
        AlertDialog alertDialog = dialogBuilder.create();
        alertDialog.show();
    }

    private void performRateStoreRequest(String storeName, int rating) {
        if (!networkManager.isConnected()) {
            showToast("Not connected to server. Cannot submit rating.");
            return;
        }
        RateStoreRequest request = new RateStoreRequest(storeName, rating);
        Log.d(TAG, "Submitting rating for " + storeName + ": " + rating + " stars");
        showToast("Submitting rating...");

        executorService.execute(() -> {
            Response response = networkManager.sendRateRequest(request);
            mainThreadHandler.post(() -> {
                if (response != null && response.getStatus() == Response.Status.SUCCESS) {
                    showToast("Rating submitted successfully for " + storeName + "!");
                    Log.i(TAG, "Rating submitted: " + response.getMessage());
                } else {
                    String errorMsg = "Failed to submit rating.";
                    if (response != null && response.getMessage() != null) {
                        errorMsg += " Server: " + response.getMessage();
                    } else if (response == null) {
                        errorMsg = "Network error or server unavailable during rating.";
                    }
                    showToast(errorMsg);
                    Log.e(TAG, "Failed to submit rating. Response: " + response);
                }
            });
        });
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (drawerToggle.onOptionsItemSelected(item)) {
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public boolean onNavigationItemSelected(@NonNull MenuItem item) {
        return true;
    }

    @Override
    public void onBackPressed() {
        if (drawerLayout.isDrawerOpen(GravityCompat.START)) {
            drawerLayout.closeDrawer(GravityCompat.START);
        } else {
            super.onBackPressed();
        }
    }

    private void showToast(String message) {
        Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        Log.d(TAG, "MainActivity onDestroy called.");
        if (fusedLocationClient != null && locationCallback != null) {
            Log.d(TAG, "Removing location updates in onDestroy.");
            fusedLocationClient.removeLocationUpdates(locationCallback);
        }
        if (networkManager != null && networkManager.isConnected()) {

            Log.d(TAG, "Initiating disconnect from server in onDestroy (via executor)...");
            executorService.execute(() -> {
                networkManager.disconnect();
            });
        }
        if (executorService != null && !executorService.isShutdown()) {
            Log.d(TAG, "Shutting down ExecutorService...");
            executorService.shutdown();
        }
    }
}
