package inventory.entity;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

@Entity
@Table(
        name = "product",
        uniqueConstraints = @UniqueConstraint(
                name = "product_sku_purchase_date_key",
                columnNames = {"sku", "purchase_date"}
        )
)
public class Product {

    public static final int SKU_MAX_LENGTH = 64;
    public static final int NAME_MAX_LENGTH = 255;
    public static final int CATEGORY_MAX_LENGTH = 100;
    public static final int PRICE_PRECISION = 12;
    public static final int PRICE_SCALE = 2;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @NotBlank
    @Size(max = SKU_MAX_LENGTH)
    @Column(name = "sku", nullable = false, length = SKU_MAX_LENGTH)
    private String sku;

    @NotBlank
    @Size(max = NAME_MAX_LENGTH)
    @Column(name = "name", nullable = false, length = NAME_MAX_LENGTH)
    private String name;

    @NotBlank
    @Size(max = CATEGORY_MAX_LENGTH)
    @Column(name = "category", nullable = false, length = CATEGORY_MAX_LENGTH)
    private String category;

    @NotNull
    @Column(name = "purchase_date", nullable = false)
    private LocalDate purchaseDate;

    @NotNull
    @PositiveOrZero
    @Digits(integer = PRICE_PRECISION - PRICE_SCALE, fraction = PRICE_SCALE)
    @Column(name = "unit_price", nullable = false, precision = PRICE_PRECISION, scale = PRICE_SCALE)
    private BigDecimal unitPrice;

    @PositiveOrZero
    @Column(name = "quantity", nullable = false)
    private int quantity;

    protected Product() {
    }

    public Product(String sku, String name, String category, LocalDate purchaseDate,
                   BigDecimal unitPrice, int quantity) {
        this.sku = sku;
        this.name = name;
        this.category = category;
        this.purchaseDate = purchaseDate;
        this.unitPrice = unitPrice;
        this.quantity = quantity;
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
