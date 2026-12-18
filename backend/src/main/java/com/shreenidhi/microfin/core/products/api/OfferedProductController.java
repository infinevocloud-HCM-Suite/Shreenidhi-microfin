package com.shreenidhi.microfin.core.products.api;

import com.shreenidhi.microfin.core.products.ProductService;
import com.shreenidhi.microfin.core.settings.SettingsPermissions;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Read-only product list for application forms in the caller's workspace loan type. */
@RestController
@RequestMapping("/api/products")
public class OfferedProductController {

    private final ProductService productService;

    public OfferedProductController(ProductService productService) {
        this.productService = productService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + SettingsPermissions.PRODUCT_READ + "')")
    public List<OfferedProduct> listOffered() {
        return productService.listOffered();
    }
}
