package inventory.service;

import static java.util.Map.entry;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import inventory.dto.ProductRow;
import inventory.dto.ProductSummary;
import inventory.repository.ProductRepository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ProductService {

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

    ProductService(ProductRepository products, Clock clock) {
        this.products = products;
        this.clock = clock;
    }

    public Page<ProductRow> list(String search, String category, Pageable pageable) {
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
        return products.find(search.strip(), category, page).map(product -> ProductRow.of(product, today));
    }

    public List<String> categories() {
        return products.categories();
    }

    public ProductSummary summary() {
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
}
