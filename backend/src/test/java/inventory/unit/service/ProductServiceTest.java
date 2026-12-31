package inventory.unit.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.util.List;

import inventory.dto.ProductEntry;
import inventory.exception.InvalidProductQueryException;
import inventory.repository.ProductRepository;
import inventory.service.ProductService;

import jakarta.validation.Validator;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private Clock clock;

    @Mock
    private Validator validator;

    @InjectMocks
    private ProductService productService;

    @Test
    @DisplayName("An empty import skips the database")
    void saveNewProducts__emptyInput__skipsRepository() {
        // GIVEN an empty purchase list
        List<ProductEntry> entries = List.of();

        // WHEN the service attempts to save it
        var skipped = productService.saveNewProducts(entries);

        // THEN no repository call is necessary
        assertThat(skipped).isEmpty();
        verifyNoInteractions(productRepository);
    }

    @Test
    @DisplayName("Unsupported sort properties are rejected before querying the database")
    void listProducts__unknownSort__rejectsQuery() {
        // GIVEN a sort property outside the allowed list
        var page = PageRequest.of(0, 10, Sort.by("unknown"));

        // WHEN the product query is built
        var failure = catchThrowable(() -> productService.listProducts("", "", page));

        // THEN validation fails before database access
        assertThat(failure).isInstanceOf(InvalidProductQueryException.class).hasMessageContaining("unknown");
        verifyNoInteractions(productRepository);
    }
}
