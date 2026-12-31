package inventory.controller;

import java.util.List;

import inventory.dto.ProductRow;
import inventory.dto.ProductSummary;
import inventory.entity.Product;
import inventory.service.ProductService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.constraints.Size;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Products")
@RestController
@RequestMapping("/api/products")
class ProductController {

    private final ProductService productService;

    ProductController(ProductService productService) {
        this.productService = productService;
    }

    @Operation(summary = "Search inventory entries",
            description = "Pages start at zero. Sort by sku, name, category, purchaseDate, unitPrice, quantity "
                    + "or stockAgeDays. Example: stockAgeDays,desc.")
    @GetMapping
    PagedModel<ProductRow> listProducts(
            @Parameter(description = "Case-insensitive text in the SKU or name")
            @RequestParam(defaultValue = "") @Size(max = Product.NAME_MAX_LENGTH) String search,
            @Parameter(description = "Exact category name")
            @RequestParam(defaultValue = "") @Size(max = Product.CATEGORY_MAX_LENGTH) String category,
            @ParameterObject Pageable pageable
    ) {
        return new PagedModel<>(productService.listProducts(search, category, pageable));
    }

    @Operation(summary = "List distinct categories alphabetically")
    @GetMapping("/categories")
    List<String> getCategories() {
        return productService.getCategories();
    }

    @Operation(summary = "Get totals and average stock age across the entire inventory")
    @GetMapping("/summary")
    ProductSummary getInventorySummary() {
        return productService.getInventorySummary();
    }
}
