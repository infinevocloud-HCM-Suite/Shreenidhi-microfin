import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Chip,
  FormControlLabel,
  LinearProgress,
  Stack,
  Switch,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useSelector } from 'react-redux';
import type { RootState } from '../../../app/store';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatMoney } from '../../../shared/format';
import { Can } from '../auth/Can';
import { useCan } from '../auth/useCan';
import { settingsApi, type ProductResponse } from './api';
import { ProductFormDialog } from './ProductFormDialog';

export function ProductsTab() {
  const { t } = useTranslation(['settings', 'errors']);
  const workspace = useSelector((s: RootState) => s.auth.workspace) ?? 'BUSINESS';
  const canEdit = useCan('settings.product.edit');

  const [products, setProducts] = useState<ProductResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [includeInactive, setIncludeInactive] = useState(true);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [dialog, setDialog] = useState<{
    mode: 'add' | 'edit' | 'view';
    product: ProductResponse | null;
    notice?: string;
  } | null>(null);

  const load = useCallback(async () => {
    setErrorMsg(null);
    setLoading(true);
    try {
      const data = await settingsApi.listProducts(includeInactive);
      setProducts(data);
    } catch (err) {
      setErrorMsg(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [includeInactive, t]);

  useEffect(() => {
    void load();
  }, [load]);

  const formatRate = (p: ProductResponse) =>
    p.rateBasis === 'MONTHLY'
      ? t('settings:products.rateDisplayMonthly', { rate: p.interestRate })
      : t('settings:products.rateDisplayAnnual', { rate: p.interestRate });

  return (
    <Stack spacing={2}>
      {loading && <LinearProgress />}
      {errorMsg && <Alert severity="error">{errorMsg}</Alert>}

      <Stack direction="row" justifyContent="space-between" alignItems="center" flexWrap="wrap" gap={1}>
        <FormControlLabel
          control={
            <Switch
              checked={includeInactive}
              onChange={(e) => setIncludeInactive(e.target.checked)}
            />
          }
          label={t('settings:products.includeInactive')}
        />
        <Can action="settings.product.edit">
          <Button
            variant="contained"
            onClick={() => setDialog({ mode: 'add', product: null })}
          >
            {t('settings:actions.addProduct')}
          </Button>
        </Can>
      </Stack>

      <TableContainer>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>{t('settings:products.code')}</TableCell>
              <TableCell>{t('settings:products.name')}</TableCell>
              <TableCell>{t('settings:products.rate')}</TableCell>
              <TableCell>{t('settings:products.amountBand')}</TableCell>
              <TableCell>{t('settings:lists.status')}</TableCell>
              <TableCell align="right" />
            </TableRow>
          </TableHead>
          <TableBody>
            {products.length === 0 ? (
              <TableRow>
                <TableCell colSpan={6}>{t('settings:products.empty')}</TableCell>
              </TableRow>
            ) : (
              products.map((p) => (
                <TableRow key={p.id}>
                  <TableCell>{p.code}</TableCell>
                  <TableCell>
                    <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap">
                      <Box component="span">{p.name}</Box>
                      {p.isDefault && (
                        <Chip
                          size="small"
                          color="primary"
                          label={t('settings:products.defaultChip')}
                        />
                      )}
                    </Stack>
                  </TableCell>
                  <TableCell>{formatRate(p)}</TableCell>
                  <TableCell>
                    {`${formatMoney(p.minAmount)} – ${formatMoney(p.maxAmount)}`}
                  </TableCell>
                  <TableCell>
                    <Chip
                      size="small"
                      color={p.active ? 'success' : 'default'}
                      label={
                        p.active
                          ? t('settings:products.activeChip')
                          : t('settings:products.inactiveChip')
                      }
                    />
                  </TableCell>
                  <TableCell align="right">
                    <Button
                      size="small"
                      onClick={() =>
                        setDialog({ mode: canEdit ? 'edit' : 'view', product: p })
                      }
                    >
                      {canEdit ? t('settings:actions.edit') : t('settings:actions.view')}
                    </Button>
                  </TableCell>
                </TableRow>
              ))
            )}
          </TableBody>
        </Table>
      </TableContainer>

      {dialog && (
        <ProductFormDialog
          key={`${dialog.mode}-${dialog.product?.id ?? 'new'}-${dialog.product?.version ?? 0}`}
          open
          mode={dialog.mode}
          workspace={workspace}
          product={dialog.product}
          onClose={() => setDialog(null)}
          onSaved={load}
          onReloadProduct={async (id) => {
            const fresh = await settingsApi.getProduct(id);
            await load();
            return fresh;
          }}
          onConflictReloaded={(fresh) =>
            setDialog({ mode: 'edit', product: fresh, notice: t('settings:products.conflictReloaded') })
          }
          initialNotice={dialog.notice ?? null}
        />
      )}
    </Stack>
  );
}
