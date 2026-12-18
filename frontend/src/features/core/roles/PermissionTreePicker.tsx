import { useMemo, useState } from 'react';
import ExpandLessIcon from '@mui/icons-material/ExpandLess';
import ExpandMoreIcon from '@mui/icons-material/ExpandMore';
import UnfoldLessIcon from '@mui/icons-material/UnfoldLess';
import UnfoldMoreIcon from '@mui/icons-material/UnfoldMore';
import {
  Alert,
  Box,
  Button,
  Checkbox,
  Chip,
  FormControlLabel,
  IconButton,
  MenuItem,
  Select,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import type { ApiFieldError, RoleLoanType } from '../../../shared/api/types';
import {
  filterTreeBySearch,
  filterTreeForRole,
  flattenNodes,
  getNodeCheckState,
  toggleNodeGrant,
} from './permissionTree';
import type { DataScope, PermissionNode } from './rolesApi';

export interface PermissionTreePickerProps {
  catalogue: readonly PermissionNode[];
  appliesTo: RoleLoanType;
  value: Record<string, DataScope>;
  onChange: (next: Record<string, DataScope>) => void;
  readOnly?: boolean;
  serverErrors?: readonly ApiFieldError[];
  highlightedCodes?: ReadonlySet<string>;
}

const SCOPE_OPTIONS: readonly DataScope[] = ['OWN', 'BRANCH', 'ALL'];

export function PermissionTreePicker({
  catalogue,
  appliesTo,
  value,
  onChange,
  readOnly = false,
  serverErrors = [],
  highlightedCodes = new Set(),
}: PermissionTreePickerProps) {
  const { t } = useTranslation(['roles', 'errors']);
  const [search, setSearch] = useState('');
  const [expanded, setExpanded] = useState<Record<string, boolean>>({});

  const roleFiltered = useMemo(
    () => filterTreeForRole(catalogue, appliesTo),
    [catalogue, appliesTo],
  );
  const visibleNodes = useMemo(
    () => filterTreeBySearch(roleFiltered, search),
    [roleFiltered, search],
  );
  const allCodes = useMemo(
    () => flattenNodes(roleFiltered).map((n) => n.code),
    [roleFiltered],
  );
  const selectedCount = Object.keys(value).length;
  const isSearching = search.trim().length > 0;
  const anyExpanded = allCodes.some((c) => expanded[c]);

  function handleExpandToggleAll() {
    if (anyExpanded) {
      setExpanded({});
    } else {
      const all: Record<string, boolean> = {};
      for (const code of allCodes) {
        all[code] = true;
      }
      setExpanded(all);
    }
  }

  function isNodeExpanded(node: PermissionNode): boolean {
    if (isSearching) return true;
    if (expanded[node.code] !== undefined) return expanded[node.code];
    // Expand root/ancestor nodes that already hold checked grants so saved roles read easily.
    return flattenNodes(node.children).some((c) => Boolean(value[c.code]));
  }

  function renderNode(node: PermissionNode, depth: number) {
    const hasChildren = node.children.length > 0;
    const isOpen = hasChildren && isNodeExpanded(node);
    const checkState = getNodeCheckState(node, value);
    const isHighlighted = highlightedCodes.has(node.code);
    const selectedScope = value[node.code];

    return (
      <Box key={node.code}>
        <Stack
          direction="row"
          alignItems="center"
          justifyContent="space-between"
          data-permission-code={node.code}
          data-highlighted={isHighlighted ? 'true' : 'false'}
          sx={{
            pl: depth * 3 + 1,
            pr: 1,
            py: 0.5,
            borderRadius: 1,
            border: isHighlighted ? '1px solid' : '1px solid transparent',
            borderColor: isHighlighted ? 'error.main' : 'transparent',
            bgcolor: isHighlighted ? 'error.50' : 'transparent',
            '&:hover': { bgcolor: isHighlighted ? 'error.50' : 'action.hover' },
          }}
        >
          <Stack direction="row" alignItems="center" spacing={0.5} sx={{ minWidth: 0, flex: 1 }}>
            {hasChildren ? (
              <IconButton
                size="small"
                aria-label={node.label}
                onClick={() =>
                  setExpanded((prev) => ({
                    ...prev,
                    [node.code]: !isOpen,
                  }))
                }
              >
                {isOpen ? <ExpandLessIcon fontSize="small" /> : <ExpandMoreIcon fontSize="small" />}
              </IconButton>
            ) : (
              <Box sx={{ width: 28, flexShrink: 0 }} />
            )}

            <FormControlLabel
              sx={{ m: 0, minWidth: 0, flex: 1 }}
              control={
                <Checkbox
                  size="small"
                  checked={Boolean(value[node.code])}
                  indeterminate={checkState === 'indeterminate'}
                  disabled={readOnly}
                  inputProps={{ 'aria-label': node.label }}
                  onChange={(_, checked) =>
                    onChange(toggleNodeGrant(roleFiltered, value, node.code, checked))
                  }
                />
              }
              label={
                <Stack direction="row" alignItems="center" spacing={1} flexWrap="wrap">
                  <Typography variant="body2" fontWeight={depth === 0 ? 600 : 400}>
                    {node.label}
                  </Typography>
                  <Typography variant="caption" color="text.secondary">
                    {node.code}
                  </Typography>
                  {node.loanType !== 'BOTH' && (
                    <Chip
                      size="small"
                      variant="outlined"
                      label={t(`roles:appliesTo.${node.loanType}`)}
                    />
                  )}
                </Stack>
              }
            />
          </Stack>

          {selectedScope && node.scopeApplies && (
            <Select<DataScope>
              size="small"
              value={selectedScope}
              disabled={readOnly}
              aria-label={`${node.code} ${t('roles:picker.scopeLabel')}`}
              onChange={(e) =>
                onChange({
                  ...value,
                  [node.code]: e.target.value as DataScope,
                })
              }
              sx={{ minWidth: 110, ml: 1 }}
            >
              {SCOPE_OPTIONS.map((scope) => (
                <MenuItem key={scope} value={scope}>
                  {t(`roles:scope.${scope}`)}
                </MenuItem>
              ))}
            </Select>
          )}
        </Stack>

        {hasChildren && isOpen && node.children.map((child) => renderNode(child, depth + 1))}
      </Box>
    );
  }

  return (
    <Stack spacing={1.5}>
      <Stack
        direction={{ xs: 'column', sm: 'row' }}
        spacing={1.5}
        alignItems={{ sm: 'center' }}
        justifyContent="space-between"
      >
        <TextField
          size="small"
          value={search}
          onChange={(e) => setSearch(e.target.value)}
          placeholder={t('roles:searchPlaceholder')}
          sx={{ minWidth: { sm: 280 } }}
        />

        <Stack direction="row" spacing={1.5} alignItems="center">
          <Typography variant="body2" color="text.secondary">
            {t('roles:picker.selectedCount', { count: selectedCount })}
          </Typography>
          <Button
            size="small"
            variant="outlined"
            startIcon={anyExpanded ? <UnfoldLessIcon /> : <UnfoldMoreIcon />}
            onClick={handleExpandToggleAll}
          >
            {anyExpanded ? t('roles:picker.collapseAll') : t('roles:picker.expandAll')}
          </Button>
        </Stack>
      </Stack>

      {serverErrors.length > 0 && (
        <Alert severity="error" role="alert">
          <Stack spacing={0.5}>
            {serverErrors.map((err, idx) => (
              <Typography key={`${err.code}-${idx}`} variant="body2">
                {t(`errors:${err.code}`, { defaultValue: err.message })}
              </Typography>
            ))}
          </Stack>
        </Alert>
      )}

      <Box
        sx={{
          border: '1px solid',
          borderColor: 'divider',
          borderRadius: 1,
          p: 1,
        }}
      >
        {visibleNodes.length === 0 ? (
          <Typography variant="body2" color="text.secondary" sx={{ p: 2 }}>
            {t('roles:picker.empty')}
          </Typography>
        ) : (
          visibleNodes.map((root) => renderNode(root, 0))
        )}
      </Box>
    </Stack>
  );
}

