import { useEffect, useMemo, useState } from 'react';
import {
  Alert,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  FormControl,
  InputLabel,
  MenuItem,
  Paper,
  Select,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { useNotify } from '../../../shared/feedback/useNotify';
import { useCan } from '../../core/auth/useCan';
import type { ProductOption } from '../../business/pipeline/pipelineApi';
import type { RepaymentFrequency } from '../../business/pipeline/types';
import { QuoteBox } from '../../ledger/quote/QuoteBox';
import { useQuote } from '../../ledger/quote/useQuote';
import { membersApi, type MemberListRow } from '../members/membersApi';
import { groupPipelineApi } from './groupPipelineApi';
import type { GroupApplicationDetail } from './types';

interface GroupApplyStageFormProps {
  open: boolean;
  editing: GroupApplicationDetail | null;
  onClose: () => void;
  onSaved: (app: GroupApplicationDetail) => void;
}

export function GroupApplyStageForm({
  open,
  editing,
  onClose,
  onSaved,
}: GroupApplyStageFormProps) {
  const { t } = useTranslation(['pipeline', 'errors']);
  const notify = useNotify();
  const canOverrideRate = useCan('loan.rate.override');

  const [products, setProducts] = useState<ProductOption[]>([]);
  const [memberQuery, setMemberQuery] = useState('');
  const [memberOptions, setMemberOptions] = useState<MemberListRow[]>([]);
  const [selectedMemberId, setSelectedMemberId] = useState<number | ''>('');
  const [productId, setProductId] = useState<number | ''>('');
  const [requestedAmount, setRequestedAmount] = useState('');
  const [tenureMonths, setTenureMonths] = useState<number | ''>('');
  const [repaymentFrequency, setRepaymentFrequency] = useState<RepaymentFrequency>('WEEKLY');
  const [interestRate, setInterestRate] = useState('');
  const [loanPurpose, setLoanPurpose] = useState('');
  const [remarks, setRemarks] = useState('');
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!open) return;
    groupPipelineApi
      .products()
      .then((list) => {
        setProducts(list);
        if (!editing && list.length > 0) {
          const def = list.find((p) => p.isDefault) ?? list[0];
          setProductId((prev) => (prev === '' ? def.id : prev));
          if (def.allowedFrequencies.length > 0) {
            setRepaymentFrequency(def.allowedFrequencies[0]);
          }
        }
      })
      .catch(() => setProducts([]));
  }, [open, editing]);

  useEffect(() => {
    if (!open) return;
    setError(null);
    if (editing) {
      setSelectedMemberId(editing.member?.id ?? '');
      setProductId(editing.productId);
      setRequestedAmount(String(editing.requestedAmount));
      setTenureMonths(editing.tenureMonths);
      setRepaymentFrequency(editing.repaymentFrequency);
      setInterestRate(editing.rateOverriddenBy ? String(editing.interestRate) : '');
      setLoanPurpose(editing.loanPurpose ?? '');
      setRemarks('');
    } else {
      setSelectedMemberId('');
      setRequestedAmount('');
      setTenureMonths('');
      setInterestRate('');
      setLoanPurpose('');
      setRemarks('');
    }
  }, [open, editing]);

  const selectedProduct = useMemo(
    () => products.find((p) => p.id === productId) ?? null,
    [products, productId]
  );

  const allowedTenures = useMemo(() => {
    if (!selectedProduct) return [];
    const amt = Number(requestedAmount);
    if (!Number.isFinite(amt) || amt <= 0) {
      return [...new Set(selectedProduct.ranges.flatMap((r) => r.tenuresMonths))].sort(
        (a, b) => a - b
      );
    }
    const match = selectedProduct.ranges.find((r) => amt >= r.minAmount && amt <= r.maxAmount);
    return match ? match.tenuresMonths : [];
  }, [selectedProduct, requestedAmount]);

  const quote = useQuote(
    productId && Number(requestedAmount) > 0 && tenureMonths
      ? {
          productId: Number(productId),
          amount: Number(requestedAmount),
          tenureMonths: Number(tenureMonths),
          frequency: repaymentFrequency,
          interestRate: interestRate ? Number(interestRate) : undefined,
        }
      : null
  );

  async function searchMembers() {
    try {
      const res = await membersApi.list({
        q: memberQuery.trim() || undefined,
        status: ['ACTIVE'],
        page: 0,
        size: 15,
      });
      setMemberOptions(res.content);
    } catch (err) {
      setError(resolveErrorMessage(toApiError(err), t));
    }
  }

  async function handleSubmit() {
    setError(null);
    if (!editing && !selectedMemberId) {
      setError(t('pipeline:group.selectMemberRequired'));
      return;
    }
    if (!productId || !requestedAmount || !tenureMonths) {
      setError(t('pipeline:group.fillRequiredTerms'));
      return;
    }

    setSaving(true);
    try {
      const rateOverride =
        canOverrideRate && selectedProduct?.allowRateOverride && interestRate.trim() !== ''
          ? Number(interestRate)
          : null;

      let saved: GroupApplicationDetail;
      if (editing) {
        saved = await groupPipelineApi.update(editing.id, {
          productId: Number(productId),
          requestedAmount: Number(requestedAmount),
          tenureMonths: Number(tenureMonths),
          repaymentFrequency,
          interestRate: rateOverride,
          loanPurpose: loanPurpose.trim() || null,
          version: editing.version,
          remarks: remarks.trim() || null,
        });
        notify.success(t('pipeline:group.resubmittedSuccess'));
      } else {
        saved = await groupPipelineApi.create({
          memberId: Number(selectedMemberId),
          productId: Number(productId),
          requestedAmount: Number(requestedAmount),
          tenureMonths: Number(tenureMonths),
          repaymentFrequency,
          interestRate: rateOverride,
          loanPurpose: loanPurpose.trim() || null,
        });
        notify.success(t('pipeline:group.createdSuccess'));
      }
      onSaved(saved);
      onClose();
    } catch (err) {
      setError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setSaving(false);
    }
  }

  return (
    <Dialog open={open} onClose={onClose} maxWidth="md" fullWidth>
      <DialogTitle>
        {editing ? t('pipeline:group.editApplicationTitle') : t('pipeline:group.newApplicationTitle')}
      </DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ mt: 1 }}>
          {error && <Alert severity="error">{error}</Alert>}

          {!editing ? (
            <Paper variant="outlined" sx={{ p: 2 }}>
              <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5} alignItems="center">
                <TextField
                  size="small"
                  fullWidth
                  label={t('pipeline:group.searchMember')}
                  value={memberQuery}
                  onChange={(e) => setMemberQuery(e.target.value)}
                />
                <Button variant="outlined" onClick={searchMembers}>
                  {t('pipeline:group.findMember')}
                </Button>
              </Stack>
              <FormControl fullWidth size="small" sx={{ mt: 1.5 }}>
                <InputLabel id="group-member-select-label">{t('pipeline:group.member')}</InputLabel>
                <Select
                  labelId="group-member-select-label"
                  label={t('pipeline:group.member')}
                  value={selectedMemberId}
                  onChange={(e) => setSelectedMemberId(Number(e.target.value))}
                >
                  {memberOptions.map((m) => (
                    <MenuItem key={m.id} value={m.id}>
                      {m.memberNumber} — {m.name} ({m.phone ?? '—'})
                    </MenuItem>
                  ))}
                </Select>
              </FormControl>
            </Paper>
          ) : (
            <Typography variant="subtitle2">
              {editing.applicationNumber} — {editing.member?.name} ({editing.centreName})
            </Typography>
          )}

          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2}>
            <FormControl fullWidth size="small">
              <InputLabel id="group-product-label">{t('pipeline:group.product')}</InputLabel>
              <Select
                labelId="group-product-label"
                label={t('pipeline:group.product')}
                value={productId}
                onChange={(e) => setProductId(Number(e.target.value))}
              >
                {products.map((p) => (
                  <MenuItem key={p.id} value={p.id}>
                    {p.name} ({p.code})
                  </MenuItem>
                ))}
              </Select>
            </FormControl>

            <TextField
              size="small"
              fullWidth
              type="number"
              label={t('pipeline:group.requestedAmount')}
              value={requestedAmount}
              onChange={(e) => setRequestedAmount(e.target.value)}
            />
          </Stack>

          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2}>
            <FormControl fullWidth size="small">
              <InputLabel id="group-tenure-label">{t('pipeline:group.tenureMonths')}</InputLabel>
              <Select
                labelId="group-tenure-label"
                label={t('pipeline:group.tenureMonths')}
                value={tenureMonths}
                onChange={(e) => setTenureMonths(Number(e.target.value))}
              >
                {allowedTenures.map((m) => (
                  <MenuItem key={m} value={m}>
                    {m}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>

            <FormControl fullWidth size="small">
              <InputLabel id="group-freq-label">{t('pipeline:group.frequency')}</InputLabel>
              <Select
                labelId="group-freq-label"
                label={t('pipeline:group.frequency')}
                value={repaymentFrequency}
                onChange={(e) => setRepaymentFrequency(e.target.value as RepaymentFrequency)}
              >
                {(selectedProduct?.allowedFrequencies ?? ['WEEKLY']).map((f) => (
                  <MenuItem key={f} value={f}>
                    {f}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>
          </Stack>

          {canOverrideRate && selectedProduct?.allowRateOverride && (
            <TextField
              size="small"
              type="number"
              label={t('pipeline:group.rateOverride')}
              value={interestRate}
              onChange={(e) => setInterestRate(e.target.value)}
            />
          )}

          <TextField
            size="small"
            fullWidth
            label={t('pipeline:group.loanPurpose')}
            value={loanPurpose}
            onChange={(e) => setLoanPurpose(e.target.value)}
          />

          {editing && (
            <TextField
              size="small"
              fullWidth
              label={t('pipeline:group.remarks')}
              value={remarks}
              onChange={(e) => setRemarks(e.target.value)}
            />
          )}

          <QuoteBox quote={quote.quote} loading={quote.loading} error={quote.error} />
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose} disabled={saving}>
          {t('pipeline:group.cancel')}
        </Button>
        <Button variant="contained" onClick={handleSubmit} disabled={saving}>
          {editing ? t('pipeline:group.resubmit') : t('pipeline:group.submit')}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
