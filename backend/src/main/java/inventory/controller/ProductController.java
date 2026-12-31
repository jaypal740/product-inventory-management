package inventory.controller;

import java.util.List;

import inventory.dto.ProductRow;
import inventory.dto.ProductSummary;
import inventory.entity.Product;
import inventory.service.ProductService;

import jakarta.validation.constraints.Size;

import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/products")
class ProductController {

    private final ProductService productService;

    ProductController(ProductService productService) {
        this.productService = productService;
    }

    @GetMapping
    PagedModel<ProductRow> listProducts(
            @RequestParam(defaultValue = "") @Size(max = Product.NAME_MAX_LENGTH) String search,
            @RequestParam(defaultValue = "") @Size(max = Product.CATEGORY_MAX_LENGTH) String category,
            Pageable pageable
    ) {
        return new PagedModel<>(productService.listProducts(search, category, pageable));
    }

    @GetMapping("/categories")
    List<String> getCategories() {
        return productService.getCategories();
    }

    @GetMapping("/summary")
    ProductSummary getInventorySummary() {
        return productService.getInventorySummary();
    }
}
