import { FormControl, InputLabel, MenuItem, Select } from '@mui/material';
import { useTranslation } from 'react-i18next';
import type { FilterOption, FilterValue } from '../types';

interface SelectFieldProps {
  labelKey: string;
  options: FilterOption[];
  multiple?: boolean;
  value: FilterValue;
  onChange: (next: FilterValue) => void;
}

export function SelectField({
  labelKey,
  options,
  multiple = false,
  value,
  onChange,
}: SelectFieldProps) {
  const { t } = useTranslation(['shared', 'common']);
  const labelId = `filter-select-${labelKey}`;

  if (multiple) {
    const selected = Array.isArray(value) ? value : [];
    return (
      <FormControl size="small" sx={{ minWidth: 160 }}>
        <InputLabel id={labelId}>{t(labelKey)}</InputLabel>
        <Select<string[]>
          labelId={labelId}
          multiple
          label={t(labelKey)}
          value={selected}
          onChange={(e) => {
            const raw = e.target.value;
            onChange(typeof raw === 'string' ? raw.split(',') : raw);
          }}
        >
          {options.map((opt) => (
            <MenuItem key={opt.value} value={opt.value}>
              {opt.labelKey ? t(opt.labelKey) : (opt.label ?? opt.value)}
            </MenuItem>
          ))}
        </Select>
      </FormControl>
    );
  }

  const singleValue = typeof value === 'string' ? value : '';
  return (
    <FormControl size="small" sx={{ minWidth: 160 }}>
      <InputLabel id={labelId}>{t(labelKey)}</InputLabel>
      <Select<string>
        labelId={labelId}
        label={t(labelKey)}
        value={singleValue}
        onChange={(e) => onChange(e.target.value || null)}
      >
        <MenuItem value="">{t('shared:filters.allOptions')}</MenuItem>
        {options.map((opt) => (
          <MenuItem key={opt.value} value={opt.value}>
            {opt.labelKey ? t(opt.labelKey) : (opt.label ?? opt.value)}
          </MenuItem>
        ))}
      </Select>
    </FormControl>
  );
}
