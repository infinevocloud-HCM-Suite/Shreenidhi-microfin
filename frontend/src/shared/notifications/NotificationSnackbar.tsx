import Alert from '@mui/material/Alert';
import Snackbar from '@mui/material/Snackbar';
import { useMediaQuery, useTheme } from '@mui/material';
import { useDispatch, useSelector } from 'react-redux';
import type { AppDispatch, RootState } from '../../app/store';
import { clearNotification } from './notificationsSlice';

export function NotificationSnackbar() {
  const theme = useTheme();
  const isPhone = useMediaQuery(theme.breakpoints.down('md'));
  const dispatch = useDispatch<AppDispatch>();
  const current = useSelector((state: RootState) => state.notifications.current);

  return (
    <Snackbar
      key={current?.id ?? 'none'}
      open={Boolean(current)}
      autoHideDuration={current?.autoHideDuration ?? null}
      onClose={(_event, reason) => {
        if (reason === 'clickaway' && current?.severity === 'error') {
          return;
        }
        dispatch(clearNotification());
      }}
      anchorOrigin={{
        vertical: 'bottom',
        horizontal: isPhone ? 'center' : 'left',
      }}
    >
      {current ? (
        <Alert
          onClose={() => dispatch(clearNotification())}
          severity={current.severity}
          variant="filled"
          sx={{ width: '100%' }}
        >
          {current.message}
        </Alert>
      ) : undefined}
    </Snackbar>
  );
}
