package inventory.controller;

import java.util.List;

import inventory.dto.ProductRow;
import inventory.dto.ProductSummary;
import inventory.service.ProductService;

import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/products")
class ProductController {

    private final ProductService products;

    ProductController(ProductService products) {
        this.products = products;
    }

    @GetMapping
    PagedModel<ProductRow> list(
            @RequestParam(defaultValue = "") String search,
            @RequestParam(defaultValue = "") String category,
            Pageable pageable
    ) {
        return new PagedModel<>(products.list(search, category, pageable));
    }

    @GetMapping("/categories")
    List<String> categories() {
        return products.categories();
    }

    @GetMapping("/summary")
    ProductSummary summary() {
        return products.summary();
    }
}
