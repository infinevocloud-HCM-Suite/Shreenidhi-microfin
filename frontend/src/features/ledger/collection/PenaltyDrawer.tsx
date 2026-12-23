import CloseIcon from '@mui/icons-material/Close';
import {
  Box,
  Drawer,
  IconButton,
  Stack,
  Typography,
  useMediaQuery,
  useTheme,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { PenaltyListPanel } from '../penalties/PenaltyListPanel';
import type { DueLoanRow } from './collectionApi';

interface PenaltyDrawerProps {
  row: DueLoanRow | null;
  onClose: () => void;
  onChanged: () => void;
}

export function PenaltyDrawer({ row, onClose, onChanged }: PenaltyDrawerProps) {
  const { t } = useTranslation(['collection']);
  const theme = useTheme();
  const isPhone = useMediaQuery(theme.breakpoints.down('md'));

  return (
    <Drawer
      anchor={isPhone ? 'bottom' : 'right'}
      open={Boolean(row)}
      onClose={onClose}
      PaperProps={{
        sx: isPhone
          ? { maxHeight: '85vh', borderTopLeftRadius: 12, borderTopRightRadius: 12 }
          : { width: { md: 680 }, maxWidth: '100vw' },
      }}
      data-testid="penalty-drawer"
    >
      <Box sx={{ p: 2 }}>
        <Stack direction="row" justifyContent="space-between" alignItems="center" sx={{ mb: 2 }}>
          <Box>
            <Typography variant="h6">
              {row ? t('collection:dialogs.penaltiesTitle', { loanNumber: row.loanNumber }) : ''}
            </Typography>
            {row?.borrowerName ? (
              <Typography variant="body2" color="text.secondary">
                {row.borrowerName}
              </Typography>
            ) : null}
          </Box>
          <IconButton aria-label={t('collection:actions.close')} onClick={onClose}>
            <CloseIcon />
          </IconButton>
        </Stack>
        {row ? <PenaltyListPanel loanId={row.loanId} onChanged={() => onChanged()} /> : null}
      </Box>
    </Drawer>
  );
}

