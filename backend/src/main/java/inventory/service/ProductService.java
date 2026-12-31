package inventory.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import inventory.dto.ImportResult.KnownRow;
import inventory.dto.ProductEntry;
import inventory.dto.ProductRow;
import inventory.dto.ProductSummary;
import inventory.entity.Product;
import inventory.exception.InvalidProductQueryException;
import inventory.repository.ProductRepository;

import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ProductService {

    private static final String STOCK_AGE_DAYS = "stockAgeDays";
    private static final String PURCHASE_DATE = "purchaseDate";
    private static final Set<String> SORTABLE_PROPERTIES = Set.of(
            "sku", "name", "category", PURCHASE_DATE, "unitPrice", "quantity", STOCK_AGE_DAYS);

    private final ProductRepository productRepository;
    private final Clock clock;
    private final Validator validator;

    ProductService(ProductRepository productRepository, Clock clock, Validator validator) {
        this.productRepository = productRepository;
        this.clock = clock;
        this.validator = validator;
    }

    @Transactional
    public List<KnownRow> saveNewProducts(List<ProductEntry> entries) {
        if (entries.isEmpty()) {
            return List.of();
        }

        List<Product> products = new ArrayList<>(entries.size());
        for (ProductEntry entry : entries) {
            var product = new Product(entry.sku(), entry.name(), entry.category(),
                    entry.purchaseDate(), entry.unitPrice(), entry.quantity());
            var violations = validator.validate(product);
            if (!violations.isEmpty()) {
                throw new ConstraintViolationException(violations);
            }
            products.add(product);
        }

        Set<Integer> inserted = productRepository.insertNewPurchases(products);

        List<KnownRow> duplicates = new ArrayList<>();
        for (int index = 0; index < entries.size(); index++) {
            if (!inserted.contains(index)) {
                var entry = entries.get(index);
                duplicates.add(new KnownRow(entry.row(), entry.sku(), entry.purchaseDate()));
            }
        }
        return duplicates;
    }

    public Page<ProductRow> listProducts(String search, String category, Pageable pageable) {
        // PostgreSQL text parameters cannot contain a null character.
        if (search.contains("\0") || category.contains("\0")) {
            throw new InvalidProductQueryException("The filter contains an unprintable character");
        }
        if (pageable.getOffset() > Integer.MAX_VALUE) {
            throw new InvalidProductQueryException("Page %d is out of range".formatted(pageable.getPageNumber()));
        }
        var pageRequest = PageRequest.of(
                pageable.getPageNumber(), pageable.getPageSize(), resolveProductSort(pageable.getSort()));
        var today = LocalDate.now(clock);
        return productRepository.searchProducts(search.strip(), category, pageRequest)
                .map(product -> ProductRow.of(product, today));
    }

    public List<String> getCategories() {
        return productRepository.findDistinctCategories();
    }

    public ProductSummary getInventorySummary() {
        return productRepository.getInventorySummary(LocalDate.now(clock));
    }

    private static Sort resolveProductSort(Sort requestedSort) {
        List<Sort.Order> orders = new ArrayList<>();
        for (Sort.Order order : requestedSort) {
            String property = order.getProperty();
            if (!SORTABLE_PROPERTIES.contains(property)) {
                throw new InvalidProductQueryException("Cannot sort by '%s'".formatted(property));
            }
            // Drops options such as "ignorecase", which fail on numbers and dates.
            boolean sortByAge = STOCK_AGE_DAYS.equals(property);
            var columnOrder = new Sort.Order(order.getDirection(), sortByAge ? PURCHASE_DATE : property);
            // The oldest stock has the earliest purchase date, so age sorts the opposite way.
            orders.add(sortByAge ? columnOrder.reverse() : columnOrder);
        }
        // Rows with equal values could otherwise repeat or go missing between pages.
        orders.add(Sort.Order.asc("id"));
        return Sort.by(orders);
    }
}
