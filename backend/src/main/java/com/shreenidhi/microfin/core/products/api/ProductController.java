package com.shreenidhi.microfin.core.products.api;

import com.shreenidhi.microfin.core.products.ProductService;
import com.shreenidhi.microfin.core.settings.SettingsPermissions;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.util.List;
import java.util.Set;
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
    private final Validator validator;

    public ProductController(ProductService productService, Validator validator) {
        this.productService = productService;
        this.validator = validator;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + SettingsPermissions.SETTINGS_VIEW + "')")
    public List<ProductResponse> list(@RequestParam(defaultValue = "false") boolean includeInactive) {
        return productService.list(includeInactive);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + SettingsPermissions.SETTINGS_VIEW + "')")
    public ProductResponse get(@PathVariable Long id) {
        return productService.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + SettingsPermissions.SETTINGS_PRODUCT_EDIT + "')")
    public ProductResponse create(@RequestBody ProductRequest request) {
        validate(request);
        return productService.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + SettingsPermissions.SETTINGS_PRODUCT_EDIT + "')")
    public ProductResponse update(@PathVariable Long id, @RequestBody ProductRequest request) {
        validate(request);
        return productService.update(id, request);
    }

    @PutMapping("/{id}/ranges")
    @PreAuthorize("hasAuthority('" + SettingsPermissions.SETTINGS_PRODUCT_EDIT + "')")
    public ProductResponse replaceRanges(
        @PathVariable Long id,
        @RequestBody ReplaceRangesRequest request
    ) {
        validate(request);
        return productService.replaceRanges(id, request);
    }

    @PutMapping("/{id}/documents")
    @PreAuthorize("hasAuthority('" + SettingsPermissions.SETTINGS_PRODUCT_EDIT + "')")
    public ProductResponse replaceDocuments(
        @PathVariable Long id,
        @RequestBody ReplaceDocumentsRequest request
    ) {
        validate(request);
        return productService.replaceDocuments(id, request);
    }

    private <T> void validate(T payload) {
        Set<ConstraintViolation<T>> violations = validator.validate(payload);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
    }
}
