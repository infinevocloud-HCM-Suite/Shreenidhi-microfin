import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Chip,
  Divider,
  Grid,
  Paper,
  Stack,
  Tab,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  Tabs,
  Typography,
} from '@mui/material';
import ArrowBackIcon from '@mui/icons-material/ArrowBack';
import { useTranslation } from 'react-i18next';
import { useNavigate, useParams } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatDate, formatMoney } from '../../../shared/format';
import { Can } from '../../core/auth/Can';
import { MemberDialog } from './MemberDialog';
import { MemberFilesPanel } from './MemberFilesPanel';
import { MemberIdentityDialog } from './MemberIdentityDialog';
import { MemberStatusDialog } from './MemberStatusDialog';
import { membersApi, type MemberProfileResponse, type MemberStatus } from './membersApi';

const STATUS_CHIP_COLOR: Record<MemberStatus, 'success' | 'default' | 'error'> = {
  ACTIVE: 'success',
  INACTIVE: 'default',
  BLACKLISTED: 'error',
};

export function MemberProfilePage() {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const { t } = useTranslation(['members', 'common', 'errors']);

  const [profile, setProfile] = useState<MemberProfileResponse | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [tab, setTab] = useState(0);
  const [editOpen, setEditOpen] = useState(false);
  const [identityOpen, setIdentityOpen] = useState(false);
  const [statusOpen, setStatusOpen] = useState(false);

  const load = useCallback(async () => {
    if (!id) return;
    setLoadError(null);
    try {
      const data = await membersApi.profile(Number(id));
      setProfile(data);
    } catch (err) {
      setLoadError(resolveErrorMessage(toApiError(err), t));
    }
  }, [id, t]);

  useEffect(() => {
    void load();
  }, [load]);

  if (loadError) {
    return (
      <Stack spacing={2} py={2}>
        <Button size="small" startIcon={<ArrowBackIcon />} onClick={() => navigate('/app/group/members')}>
          {t('members:actions.backToList')}
        </Button>
        <Alert
          severity="error"
          action={<Button color="inherit" size="small" onClick={() => void load()}>{t('members:actions.retry')}</Button>}
        >
          {loadError}
        </Alert>
      </Stack>
    );
  }

  if (!profile) {
    return (
      <Typography color="text.secondary" py={4} textAlign="center">
        {t('common:loading', 'Loading...')}
      </Typography>
    );
  }

  const { member, files, loans } = profile;

  return (
    <Box>
      <Button
        size="small"
        startIcon={<ArrowBackIcon />}
        onClick={() => navigate('/app/group/members')}
        sx={{ mb: 1 }}
      >
        {t('members:actions.backToList')}
      </Button>

      <Paper variant="outlined" sx={{ p: 2, mb: 2 }}>
        <Stack direction={{ xs: 'column', sm: 'row' }} justifyContent="space-between" alignItems={{ sm: 'center' }} gap={2}>
          <Box>
            <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap">
              <Typography variant="h5" fontWeight={600}>
                {member.name}
              </Typography>
              <Chip label={member.memberNumber} size="small" />
              <Chip
                size="small"
                color={STATUS_CHIP_COLOR[member.status]}
                label={t(`members:status.${member.status}`)}
              />
              {member.needsReview && (
                <Chip size="small" color="warning" label={t('members:badges.needsReview')} />
              )}
            </Stack>
            <Typography variant="body2" color="text.secondary" mt={0.5}>
              {member.branchName} · {member.phone ?? '—'} · {t('members:fields.aadhaarNumber')}: {member.aadhaarNumber ?? '—'} · {t('members:fields.panNumber')}: {member.panNumber ?? '—'}
            </Typography>
          </Box>
          <Stack direction="row" spacing={1} flexWrap="wrap">
            <Can action="member.edit">
              <Button variant="outlined" size="small" onClick={() => setEditOpen(true)}>
                {t('members:actions.edit')}
              </Button>
            </Can>
            <Can action="member.edit_identity">
              <Button variant="outlined" size="small" onClick={() => setIdentityOpen(true)}>
                {t('members:actions.changeIdentity')}
              </Button>
            </Can>
            <Can action="member.status">
              <Button variant="outlined" size="small" color="warning" onClick={() => setStatusOpen(true)}>
                {t('members:actions.changeStatus')}
              </Button>
            </Can>
          </Stack>
        </Stack>
      </Paper>

      <Tabs value={tab} onChange={(_, v: number) => setTab(v)} sx={{ mb: 2 }}>
        <Tab label={t('members:tabs.details')} />
        <Tab label={`${t('members:tabs.documents')} (${files.length})`} />
        <Tab label={`${t('members:tabs.loans')} (${loans.length})`} />
      </Tabs>

      {tab === 0 && (
        <Paper variant="outlined" sx={{ p: 2 }}>
          <Typography variant="subtitle1" fontWeight={600} mb={1}>
            {t('members:sections.personal')}
          </Typography>
          <Grid container spacing={2} mb={2}>
            <Grid size={{ xs: 12, sm: 4 }}>
              <Typography variant="caption" color="text.secondary">{t('members:fields.gender')}</Typography>
              <Typography>{member.gender ? t(`members:gender.${member.gender}`) : '—'}</Typography>
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <Typography variant="caption" color="text.secondary">{t('members:fields.maritalStatus')}</Typography>
              <Typography>{member.maritalStatus ? t(`members:maritalStatus.${member.maritalStatus}`) : '—'}</Typography>
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <Typography variant="caption" color="text.secondary">{t('members:fields.dateOfBirth')}</Typography>
              <Typography>{member.dateOfBirth ? formatDate(member.dateOfBirth) : '—'}</Typography>
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <Typography variant="caption" color="text.secondary">{t('members:fields.fatherName')}</Typography>
              <Typography>{member.fatherName ?? '—'}</Typography>
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <Typography variant="caption" color="text.secondary">{t('members:fields.motherName')}</Typography>
              <Typography>{member.motherName ?? '—'}</Typography>
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <Typography variant="caption" color="text.secondary">{t('members:fields.spouseName')}</Typography>
              <Typography>{member.spouseName ?? '—'}</Typography>
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <Typography variant="caption" color="text.secondary">{t('members:fields.occupation')}</Typography>
              <Typography>{member.occupationLabel ?? '—'}</Typography>
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <Typography variant="caption" color="text.secondary">{t('members:fields.monthlyIncome')}</Typography>
              <Typography>{member.monthlyIncome != null ? formatMoney(member.monthlyIncome) : '—'}</Typography>
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <Typography variant="caption" color="text.secondary">{t('members:fields.presentAddressLine1')}</Typography>
              <Typography>
                {[member.presentAddressLine1, member.presentAddressLine2, member.presentPincode].filter(Boolean).join(', ') || '—'}
              </Typography>
            </Grid>
          </Grid>

          {member.nominee && (
            <>
              <Divider sx={{ my: 2 }} />
              <Typography variant="subtitle1" fontWeight={600} mb={1}>
                {t('members:sections.nominee')}
              </Typography>
              <Grid container spacing={2}>
                <Grid size={{ xs: 12, sm: 4 }}>
                  <Typography variant="caption" color="text.secondary">{t('members:fields.nomineeName')}</Typography>
                  <Typography>{member.nominee.name}</Typography>
                </Grid>
                <Grid size={{ xs: 12, sm: 4 }}>
                  <Typography variant="caption" color="text.secondary">{t('members:fields.nomineeRelation')}</Typography>
                  <Typography>{member.nominee.relationLabel}</Typography>
                </Grid>
                <Grid size={{ xs: 12, sm: 4 }}>
                  <Typography variant="caption" color="text.secondary">{t('members:fields.nomineeDob')}</Typography>
                  <Typography>{member.nominee.dateOfBirth ? formatDate(member.nominee.dateOfBirth) : '—'}</Typography>
                </Grid>
                <Grid size={{ xs: 12, sm: 4 }}>
                  <Typography variant="caption" color="text.secondary">{t('members:fields.nomineePhone')}</Typography>
                  <Typography>{member.nominee.phone ?? '—'}</Typography>
                </Grid>
                <Grid size={{ xs: 12, sm: 4 }}>
                  <Typography variant="caption" color="text.secondary">{t('members:fields.nomineeAadhaar')}</Typography>
                  <Typography>{member.nominee.aadhaarNumber ?? '—'}</Typography>
                </Grid>
                <Grid size={{ xs: 12, sm: 4 }}>
                  <Typography variant="caption" color="text.secondary">{t('members:fields.nomineePan')}</Typography>
                  <Typography>{member.nominee.panNumber ?? '—'}</Typography>
                </Grid>
              </Grid>
            </>
          )}
        </Paper>
      )}

      {tab === 1 && <MemberFilesPanel memberId={member.id} hasNominee={Boolean(member.nominee)} initialFiles={files} />}

      {tab === 2 && (
        <Paper variant="outlined">
          <TableContainer>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>{t('members:loans.loanNumber')}</TableCell>
                  <TableCell>{t('members:loans.branch')}</TableCell>
                  <TableCell>{t('members:loans.status')}</TableCell>
                  <TableCell align="right">{t('members:loans.principal')}</TableCell>
                  <TableCell>{t('members:loans.disbursedOn')}</TableCell>
                  <TableCell align="right">{t('members:loans.totalDue')}</TableCell>
                  <TableCell align="right">{t('members:loans.instalmentOutstanding')}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {loans.length === 0 ? (
                  <TableRow>
                    <TableCell colSpan={7} align="center" sx={{ py: 3 }}>
                      <Typography color="text.secondary">{t('members:loans.empty')}</Typography>
                    </TableCell>
                  </TableRow>
                ) : (
                  loans.map((l) => (
                    <TableRow key={l.loanId}>
                      <TableCell>{l.loanNumber}</TableCell>
                      <TableCell>{l.branchName}</TableCell>
                      <TableCell>{l.status}</TableCell>
                      <TableCell align="right">{formatMoney(l.principal)}</TableCell>
                      <TableCell>{formatDate(l.disbursedOn)}</TableCell>
                      <TableCell align="right">{formatMoney(l.totalDue)}</TableCell>
                      <TableCell align="right">{formatMoney(l.instalmentOutstanding)}</TableCell>
                    </TableRow>
                  ))
                )}
              </TableBody>
            </Table>
          </TableContainer>
        </Paper>
      )}

      {editOpen && (
        <MemberDialog
          open={editOpen}
          member={member}
          onClose={() => setEditOpen(false)}
          onOpenIdentity={() => {
            setEditOpen(false);
            setIdentityOpen(true);
          }}
          onSaved={() => {
            setEditOpen(false);
            void load();
          }}
        />
      )}

      {identityOpen && (
        <MemberIdentityDialog
          open={identityOpen}
          member={member}
          onClose={() => setIdentityOpen(false)}
          onSaved={() => {
            setIdentityOpen(false);
            void load();
          }}
        />
      )}

      {statusOpen && (
        <MemberStatusDialog
          open={statusOpen}
          member={member}
          onClose={() => setStatusOpen(false)}
          onSaved={() => {
            setStatusOpen(false);
            void load();
          }}
        />
      )}
    </Box>
  );
}
