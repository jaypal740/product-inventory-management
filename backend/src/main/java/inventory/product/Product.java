package inventory.product;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

import org.hibernate.annotations.Immutable;

/** Read side of the product table. Rows are only ever written by an import. */
@Entity
@Immutable
public class Product {

    @Id
    private Long id;
    private String sku;
    private String name;
    private String category;
    private LocalDate purchaseDate;
    private BigDecimal unitPrice;
    private int quantity;

    protected Product() {
    }

    public Long getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public String getName() {
        return name;
    }

    public String getCategory() {
        return category;
    }

    public LocalDate getPurchaseDate() {
        return purchaseDate;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public int getQuantity() {
        return quantity;
    }
}
