import Alert from '@mui/material/Alert';
import Snackbar from '@mui/material/Snackbar';
import { useDispatch, useSelector } from 'react-redux';
import type { AppDispatch, RootState } from '../../app/store';
import { clearNotification } from './notificationsSlice';

export function NotificationSnackbar() {
  const dispatch = useDispatch<AppDispatch>();
  const current = useSelector((state: RootState) => state.notifications.current);

  return (
    <Snackbar
      open={Boolean(current)}
      autoHideDuration={6000}
      onClose={() => dispatch(clearNotification())}
      anchorOrigin={{ vertical: 'bottom', horizontal: 'center' }}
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
