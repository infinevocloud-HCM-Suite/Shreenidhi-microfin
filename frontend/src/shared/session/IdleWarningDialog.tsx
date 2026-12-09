import {
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';

interface Props {
  open: boolean;
  secondsRemaining: number;
  onStayLoggedIn: () => void;
  onLogOut: () => void;
}

export function IdleWarningDialog({ open, secondsRemaining, onStayLoggedIn, onLogOut }: Props) {
  const { t } = useTranslation(['auth']);

  return (
    <Dialog open={open} maxWidth="xs" fullWidth>
      <DialogTitle>{t('auth:idleDialog.title')}</DialogTitle>
      <DialogContent>
        <Typography variant="body2">
          {t('auth:idleDialog.body', { seconds: secondsRemaining })}
        </Typography>
      </DialogContent>
      <DialogActions>
        <Button onClick={onLogOut}>{t('auth:idleDialog.logOut')}</Button>
        <Button variant="contained" onClick={onStayLoggedIn} autoFocus>
          {t('auth:idleDialog.stayLoggedIn')}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
