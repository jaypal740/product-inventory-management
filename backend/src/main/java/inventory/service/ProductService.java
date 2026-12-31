package inventory.service;

import static java.util.Map.entry;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import inventory.dto.ImportResult.KnownRow;
import inventory.dto.ProductEntry;
import inventory.dto.ProductRow;
import inventory.dto.ProductSummary;
import inventory.entity.Product;
import inventory.repository.ProductRepository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ProductService {

    private static final Map<String, String> SORTABLE_PROPERTIES = Map.ofEntries(
            entry("sku", "sku"),
            entry("name", "name"),
            entry("category", "category"),
            entry("purchaseDate", "purchaseDate"),
            entry("unitPrice", "unitPrice"),
            entry("quantity", "quantity"),
            entry("stockAgeDays", "purchaseDate"));

    private final ProductRepository productRepository;
    private final Clock clock;

    ProductService(ProductRepository productRepository, Clock clock) {
        this.productRepository = productRepository;
        this.clock = clock;
    }

    @Transactional
    public List<KnownRow> saveNewProducts(List<ProductEntry> entries) {
        if (entries.isEmpty()) {
            return List.of();
        }

        // Serialize the duplicate check and insert while allowing inventory reads.
        productRepository.lockForImport();
        var productSkus = entries.stream().map(ProductEntry::sku).distinct().toList();
        var existingKeys = new HashSet<>(productRepository.findBySkuIn(productSkus));
        List<KnownRow> duplicates = new ArrayList<>();
        List<Product> newProducts = new ArrayList<>();

        for (ProductEntry entry : entries) {
            if (existingKeys.contains(entry.key())) {
                duplicates.add(new KnownRow(entry.row(), entry.sku(), entry.purchaseDate()));
            } else {
                newProducts.add(new Product(entry.sku(), entry.name(), entry.category(),
                        entry.purchaseDate(), entry.unitPrice(), entry.quantity()));
            }
        }

        productRepository.saveAll(newProducts);
        return duplicates;
    }

    public Page<ProductRow> listProducts(String search, String category, Pageable pageable) {
        // PostgreSQL cannot store this character, and fails when asked to look for it.
        if (search.contains("\0") || category.contains("\0")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The filter contains an unprintable character");
        }
        if (pageable.getOffset() > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Page %d is out of range".formatted(pageable.getPageNumber()));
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
            String column = SORTABLE_PROPERTIES.get(order.getProperty());
            if (column == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Cannot sort by '%s'".formatted(order.getProperty()));
            }
            // Drops options such as "ignorecase", which fail on numbers and dates.
            var columnOrder = new Sort.Order(order.getDirection(), column);
            // The oldest stock has the earliest purchase date, so age sorts the opposite way.
            orders.add(order.getProperty().equals("stockAgeDays") ? columnOrder.reverse() : columnOrder);
        }
        // Rows with equal values could otherwise repeat or go missing between pages.
        orders.add(Sort.Order.asc("id"));
        return Sort.by(orders);
    }
}
