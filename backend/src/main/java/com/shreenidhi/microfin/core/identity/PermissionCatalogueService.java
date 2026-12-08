package com.shreenidhi.microfin.core.identity;

import com.shreenidhi.microfin.core.identity.api.PermissionNode;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import com.shreenidhi.microfin.core.identity.domain.PermissionRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Builds the sorted permission catalogue tree from {@code sn_core.permission}. */
@Service
@RequiredArgsConstructor
public class PermissionCatalogueService {

    private final PermissionRepository permissionRepository;

    @Transactional(readOnly = true)
    public List<PermissionNode> tree() {
        List<Permission> ordered = permissionRepository.findAllByOrderBySortOrderAscCodeAsc();
        Map<Long, List<Permission>> childrenByParent = new LinkedHashMap<>();
        List<Permission> roots = new ArrayList<>();

        for (Permission p : ordered) {
            if (p.getParentId() == null) {
                roots.add(p);
            } else {
                childrenByParent.computeIfAbsent(p.getParentId(), k -> new ArrayList<>()).add(p);
            }
        }

        List<PermissionNode> result = new ArrayList<>(roots.size());
        for (Permission root : roots) {
            result.add(toNode(root, childrenByParent));
        }
        return List.copyOf(result);
    }

    private PermissionNode toNode(Permission entity, Map<Long, List<Permission>> childrenByParent) {
        List<Permission> childEntities = childrenByParent.getOrDefault(entity.getId(), List.of());
        List<PermissionNode> children = new ArrayList<>(childEntities.size());
        for (Permission child : childEntities) {
            children.add(toNode(child, childrenByParent));
        }
        return new PermissionNode(
            entity.getCode(),
            entity.getKind(),
            entity.getLabel(),
            entity.getLoanType(),
            entity.getSortOrder(),
            entity.isScopeApplies(),
            children
        );
    }
}

