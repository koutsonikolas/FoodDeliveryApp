package dto;

import java.io.Serializable;

public enum RequestType implements Serializable {
    ADD_STORE,     
    ADD_PRODUCT,        
    UPDATE_STOCK,       
    REMOVE_PRODUCT, 
    RATE_STORE,      
    SEARCH_STORES,      
    PURCHASE_PRODUCTS,  
    GET_STORE_PRODUCT_SALES,
    GET_AGGREGATED_SALES_BY_FOOD_CATEGORY,
    GET_AGGREGATED_SALES_BY_PRODUCT_CATEGORY,

}