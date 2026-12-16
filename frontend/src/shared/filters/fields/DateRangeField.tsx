import { useEffect, useRef, useState } from 'react';
import { Box, FormHelperText, Stack } from '@mui/material';
import { DatePicker } from '@mui/x-date-pickers/DatePicker';
import { useTranslation } from 'react-i18next';
import { APP_TIMEZONE, dayjs, toApiDate } from '../../format/date';

interface DateRangeFieldProps {
  labelKey?: string;
  fromLabelKey?: string;
  toLabelKey?: string;
  fromValue: string | null;
  toValue: string | null;
  maxSpanDays?: number;
  onChange: (from: string | null, to: string | null) => void;
}

function parseIsoDate(iso: string | null) {
  if (!iso || !iso.trim()) return null;
  const parsed = dayjs.tz(iso.trim(), APP_TIMEZONE);
  return parsed.isValid() ? parsed : null;
}

export function DateRangeField({
  labelKey,
  fromLabelKey,
  toLabelKey,
  fromValue,
  toValue,
  maxSpanDays,
  onChange,
}: DateRangeFieldProps) {
  const { t } = useTranslation(['shared']);
  const fromLabel = fromLabelKey
    ? t(fromLabelKey)
    : labelKey && labelKey !== 'shared:filters.from'
      ? `${t(labelKey)} (${t('shared:filters.from')})`
      : t(labelKey ?? 'shared:filters.from');
  const toLabel = toLabelKey
    ? t(toLabelKey)
    : labelKey && labelKey !== 'shared:filters.from'
      ? `${t(labelKey)} (${t('shared:filters.to')})`
      : t('shared:filters.to');
  const [draftFrom, setDraftFrom] = useState<string | null>(fromValue);
  const [draftTo, setDraftTo] = useState<string | null>(toValue);
  const [errorText, setErrorText] = useState<string | null>(null);
  const draftRef = useRef<{ from: string | null; to: string | null }>({
    from: fromValue,
    to: toValue,
  });

  useEffect(() => {
    draftRef.current = { from: fromValue, to: toValue };
    setDraftFrom(fromValue);
    setDraftTo(toValue);
    setErrorText(null);
  }, [fromValue, toValue]);

  function validateAndCommit(nextFrom: string | null, nextTo: string | null) {
    draftRef.current = { from: nextFrom, to: nextTo };
    setDraftFrom(nextFrom);
    setDraftTo(nextTo);

    const parsedFrom = parseIsoDate(nextFrom);
    const parsedTo = parseIsoDate(nextTo);

    if (parsedFrom && parsedTo) {
      if (parsedFrom.isAfter(parsedTo, 'day')) {
        setErrorText(t('shared:filters.dateRangeOrder'));
        return;
      }
      if (maxSpanDays && parsedTo.diff(parsedFrom, 'day') > maxSpanDays) {
        setErrorText(t('shared:filters.dateRangeSpan', { days: maxSpanDays }));
        return;
      }
    }

    setErrorText(null);
    onChange(nextFrom, nextTo);
  }

  return (
    <Box>
      <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap>
        <DatePicker
          label={fromLabel}
          format="DD-MM-YYYY"
          enableAccessibleFieldDOMStructure={false}
          value={parseIsoDate(draftFrom)}
          onChange={(d) => validateAndCommit(toApiDate(d), draftRef.current.to)}
          slotProps={{ textField: { size: 'small', sx: { width: 155 } } }}
        />
        <DatePicker
          label={toLabel}
          format="DD-MM-YYYY"
          enableAccessibleFieldDOMStructure={false}
          value={parseIsoDate(draftTo)}
          onChange={(d) => validateAndCommit(draftRef.current.from, toApiDate(d))}
          slotProps={{ textField: { size: 'small', sx: { width: 155 } } }}
        />
      </Stack>
      {errorText ? <FormHelperText error>{errorText}</FormHelperText> : null}
    </Box>
  );
}
