package com.shreenidhi.microfin.core.products.api;

import com.shreenidhi.microfin.core.products.ProductService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Administrative endpoints for loan products, ranges, penalty rules, and document checklists. */
@RestController
@RequestMapping("/api/settings/products")
public class ProductController {

    private final ProductService productService;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('settings.view')")
    public List<ProductResponse> list(@RequestParam(defaultValue = "false") boolean includeInactive) {
        return productService.list(includeInactive);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('settings.view')")
    public ProductResponse get(@PathVariable Long id) {
        return productService.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('settings.product.edit')")
    public ProductResponse create(@Valid @RequestBody ProductRequest request) {
        return productService.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('settings.product.edit')")
    public ProductResponse update(@PathVariable Long id, @Valid @RequestBody ProductRequest request) {
        return productService.update(id, request);
    }

    @PutMapping("/{id}/ranges")
    @PreAuthorize("hasAuthority('settings.product.edit')")
    public ProductResponse replaceRanges(
        @PathVariable Long id,
        @Valid @RequestBody ReplaceRangesRequest request
    ) {
        return productService.replaceRanges(id, request);
    }

    @PutMapping("/{id}/documents")
    @PreAuthorize("hasAuthority('settings.product.edit')")
    public ProductResponse replaceDocuments(
        @PathVariable Long id,
        @Valid @RequestBody ReplaceDocumentsRequest request
    ) {
        return productService.replaceDocuments(id, request);
    }
}
