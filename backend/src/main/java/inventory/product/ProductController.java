package inventory.product;

import static java.util.Map.entry;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/products")
class ProductController {

    private static final Map<String, String> SORTABLE = Map.ofEntries(
            entry("sku", "sku"),
            entry("name", "name"),
            entry("category", "category"),
            entry("purchaseDate", "purchaseDate"),
            entry("unitPrice", "unitPrice"),
            entry("quantity", "quantity"),
            entry("stockAgeDays", "purchaseDate"));

    private final ProductRepository products;
    private final Clock clock;

    ProductController(ProductRepository products, Clock clock) {
        this.products = products;
        this.clock = clock;
    }

    @GetMapping
    PagedModel<ProductRow> list(@RequestParam(defaultValue = "") String search,
                                @RequestParam(defaultValue = "") String category, Pageable pageable) {
        // PostgreSQL cannot store this character, and fails when asked to look for it.
        if (search.contains("\0") || category.contains("\0")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The filter contains an unprintable character");
        }
        if (pageable.getOffset() > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Page %d is out of range".formatted(pageable.getPageNumber()));
        }
        var page = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), toColumnSort(pageable.getSort()));
        var today = LocalDate.now(clock);
        return new PagedModel<>(products.find(search.strip(), category, page).map(product -> ProductRow.of(product, today)));
    }

    @GetMapping("/categories")
    List<String> categories() {
        return products.categories();
    }

    @GetMapping("/summary")
    ProductRepository.Summary summary() {
        return products.summarise(LocalDate.now(clock));
    }

    private static Sort toColumnSort(Sort requested) {
        List<Sort.Order> orders = new ArrayList<>();
        for (Sort.Order order : requested) {
            String column = SORTABLE.get(order.getProperty());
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

    record ProductRow(long id, String sku, String name, String category, LocalDate purchaseDate,
                      BigDecimal unitPrice, int quantity, long stockAgeDays) {

        static ProductRow of(Product product, LocalDate today) {
            return new ProductRow(product.getId(), product.getSku(), product.getName(), product.getCategory(),
                    product.getPurchaseDate(), product.getUnitPrice(), product.getQuantity(),
                    ChronoUnit.DAYS.between(product.getPurchaseDate(), today));
        }
    }
}
