import { Card, CardActionArea, CardContent, Typography } from '@mui/material';
import { Link as RouterLink } from 'react-router';

export interface StatCardProps {
  label: string;
  value: string;
  subLine?: string;
  to?: string;
  testId?: string;
}

export function StatCard({ label, value, subLine, to, testId }: StatCardProps) {
  const content = (
    <CardContent sx={{ p: { xs: 1.5, sm: 2 }, '&:last-child': { pb: { xs: 1.5, sm: 2 } } }}>
      <Typography variant="body2" color="text.secondary" noWrap title={label}>
        {label}
      </Typography>
      <Typography
        variant="h6"
        fontWeight={700}
        sx={{ mt: 0.5, fontSize: { xs: '1.05rem', sm: '1.25rem' } }}
        data-testid={testId ? `${testId}-value` : undefined}
      >
        {value}
      </Typography>
      {subLine ? (
        <Typography
          variant="caption"
          color="text.secondary"
          sx={{ display: 'block', mt: 0.5 }}
          data-testid={testId ? `${testId}-sub` : undefined}
        >
          {subLine}
        </Typography>
      ) : null}
    </CardContent>
  );

  return (
    <Card variant="outlined" sx={{ height: '100%' }} data-testid={testId}>
      {to ? (
        <CardActionArea
          component={RouterLink}
          to={to}
          sx={{ height: '100%', minHeight: 44, display: 'block', textAlign: 'left' }}
        >
          {content}
        </CardActionArea>
      ) : (
        content
      )}
    </Card>
  );
}

