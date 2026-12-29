import { useState } from 'react';
import FilterListIcon from '@mui/icons-material/FilterList';
import {
  Badge,
  Box,
  Button,
  Divider,
  Drawer,
  FormControl,
  FormHelperText,
  InputLabel,
  MenuItem,
  Select,
  Stack,
  ToggleButton,
  ToggleButtonGroup,
  Typography,
  useMediaQuery,
  useTheme,
} from '@mui/material';
import { DatePicker } from '@mui/x-date-pickers/DatePicker';
import { useTranslation } from 'react-i18next';
import { APP_TIMEZONE, dayjs, toApiDate } from '../../shared/format/date';
import type { BranchOption } from '../../shared/filters/types';

export type DashboardPeriodPreset = 'today' | 'month' | 'custom';

export interface DashboardFiltersProps {
  showPeriod: boolean;
  showBranch: boolean;
  period: DashboardPeriodPreset;
  fromValue: string | null;
  toValue: string | null;
  branchIdValue: string | null;
  branches: BranchOption[];
  onPeriodChange: (next: DashboardPeriodPreset) => void;
  onCustomDatesChange: (from: string | null, to: string | null) => void;
  onBranchChange: (branchId: string | null) => void;
}

const MAX_SPAN_DAYS = 366;

export function DashboardFilters({
  showPeriod,
  showBranch,
  period,
  fromValue,
  toValue,
  branchIdValue,
  branches,
  onPeriodChange,
  onCustomDatesChange,
  onBranchChange,
}: DashboardFiltersProps) {
  const { t } = useTranslation(['dashboard']);
  const theme = useTheme();
  const isPhone = useMediaQuery(theme.breakpoints.down('md'));
  const [drawerOpen, setDrawerOpen] = useState(false);

  if (!showPeriod && !showBranch) {
    return null;
  }

  const today = dayjs().tz(APP_TIMEZONE).startOf('day');
  const parsedFrom = fromValue ? dayjs.tz(fromValue, APP_TIMEZONE) : null;
  const parsedTo = toValue ? dayjs.tz(toValue, APP_TIMEZONE) : null;
  const validFrom = parsedFrom?.isValid() ? parsedFrom : null;
  const validTo = parsedTo?.isValid() ? parsedTo : null;

  let dateError: string | null = null;
  if (period === 'custom' && validTo && validTo.isAfter(today, 'day')) {
    dateError = t('dashboard:filters.rangeFutureError');
  } else if (period === 'custom' && validFrom && validTo) {
    if (validFrom.isAfter(validTo, 'day')) {
      dateError = t('dashboard:filters.rangeOrderError');
    } else if (validTo.diff(validFrom, 'day') + 1 > MAX_SPAN_DAYS) {
      dateError = t('dashboard:filters.rangeSpanError');
    }
  }

  const selectBranchValue =
    branchIdValue && branches.some((b) => String(b.id) === branchIdValue) ? branchIdValue : '';

  const activeCount =
    (showPeriod && period !== 'today' ? 1 : 0) + (showBranch && branchIdValue ? 1 : 0);

  const controls = (
    <Stack
      direction={{ xs: 'column', md: 'row' }}
      spacing={1.5}
      alignItems={{ xs: 'stretch', md: 'center' }}
      flexWrap="wrap"
    >
      {showPeriod ? (
        <ToggleButtonGroup
          exclusive
          size="small"
          value={period}
          onChange={(_e, next: DashboardPeriodPreset | null) => {
            if (next) onPeriodChange(next);
          }}
          aria-label="period preset"
        >
          <ToggleButton value="today" sx={{ minHeight: 44 }} data-testid="period-today">
            {t('dashboard:filters.today')}
          </ToggleButton>
          <ToggleButton value="month" sx={{ minHeight: 44 }} data-testid="period-month">
            {t('dashboard:filters.month')}
          </ToggleButton>
          <ToggleButton value="custom" sx={{ minHeight: 44 }} data-testid="period-custom">
            {t('dashboard:filters.custom')}
          </ToggleButton>
        </ToggleButtonGroup>
      ) : null}

      {showPeriod && period === 'custom' ? (
        <Box>
          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
            <Box data-testid="filter-from">
              <DatePicker
                label={t('dashboard:filters.from')}
                format="DD-MM-YYYY"
                maxDate={today}
                value={validFrom}
                onChange={(val) => onCustomDatesChange(toApiDate(val), toValue)}
                slotProps={{
                  textField: {
                    size: 'small',
                    sx: { minWidth: 155, '& .MuiInputBase-root': { minHeight: 44 } },
                  },
                }}
              />
            </Box>
            <Box data-testid="filter-to">
              <DatePicker
                label={t('dashboard:filters.to')}
                format="DD-MM-YYYY"
                maxDate={today}
                value={validTo}
                onChange={(val) => onCustomDatesChange(fromValue, toApiDate(val))}
                slotProps={{
                  textField: {
                    size: 'small',
                    sx: { minWidth: 155, '& .MuiInputBase-root': { minHeight: 44 } },
                  },
                }}
              />
            </Box>
          </Stack>
          {dateError ? <FormHelperText error>{dateError}</FormHelperText> : null}
        </Box>
      ) : null}

      {showBranch ? (
        <FormControl size="small" sx={{ minWidth: 190 }}>
          <InputLabel id="dashboard-branch-label">{t('dashboard:filters.branch')}</InputLabel>
          <Select<string>
            labelId="dashboard-branch-label"
            label={t('dashboard:filters.branch')}
            value={selectBranchValue}
            onChange={(e) => onBranchChange(e.target.value || null)}
            sx={{ minHeight: 44 }}
            data-testid="dashboard-branch-select"
          >
            <MenuItem value="">{t('dashboard:filters.allBranches')}</MenuItem>
            {branches.map((branch) => (
              <MenuItem key={branch.id} value={String(branch.id)}>
                {branch.name}
              </MenuItem>
            ))}
          </Select>
        </FormControl>
      ) : null}
    </Stack>
  );

  if (isPhone) {
    return (
      <Box>
        <Badge color="primary" badgeContent={activeCount} invisible={activeCount === 0}>
          <Button
            variant="outlined"
            startIcon={<FilterListIcon />}
            onClick={() => setDrawerOpen(true)}
            sx={{ minHeight: 44 }}
            data-testid="dashboard-filters-button"
          >
            {t('dashboard:filters.button')}
          </Button>
        </Badge>
        <Drawer
          anchor="bottom"
          open={drawerOpen}
          onClose={() => setDrawerOpen(false)}
          data-testid="dashboard-filters-drawer"
        >
          <Stack spacing={2} sx={{ p: 2.5 }}>
            <Typography variant="h6">{t('dashboard:filters.button')}</Typography>
            <Divider />
            {controls}
            <Button
              variant="contained"
              onClick={() => setDrawerOpen(false)}
              sx={{ minHeight: 44 }}
            >
              {t('dashboard:filters.done')}
            </Button>
          </Stack>
        </Drawer>
      </Box>
    );
  }

  return controls;
}

