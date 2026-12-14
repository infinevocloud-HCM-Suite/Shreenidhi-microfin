import { useEffect, useState } from 'react';
import { InputAdornment, TextField } from '@mui/material';
import SearchIcon from '@mui/icons-material/Search';
import { useTranslation } from 'react-i18next';

interface SearchFieldProps {
  labelKey: string;
  value: string;
  onCommit: (next: string | null) => void;
  immediate?: boolean;
}

const DEBOUNCE_MS = 400;
const MIN_CHARS = 2;

export function SearchField({
  labelKey,
  value,
  onCommit,
  immediate = false,
}: SearchFieldProps) {
  const { t } = useTranslation();
  const [draft, setDraft] = useState(value);

  useEffect(() => {
    setDraft(value);
  }, [value]);

  useEffect(() => {
    if (immediate) return;
    if (draft === value) return;
    const trimmed = draft.trim();
    if (trimmed.length > 0 && trimmed.length < MIN_CHARS) return;

    const timer = window.setTimeout(() => {
      onCommit(trimmed === '' ? null : trimmed);
    }, DEBOUNCE_MS);
    return () => {
      window.clearTimeout(timer);
    };
  }, [draft, value, onCommit, immediate]);

  return (
    <TextField
      size="small"
      label={t(labelKey)}
      value={draft}
      onChange={(e) => {
        const next = e.target.value;
        setDraft(next);
        if (immediate) {
          const trimmed = next.trim();
          onCommit(trimmed.length >= MIN_CHARS ? trimmed : null);
        }
      }}
      slotProps={{
        input: {
          startAdornment: (
            <InputAdornment position="start">
              <SearchIcon fontSize="small" />
            </InputAdornment>
          ),
        },
      }}
      sx={{ minWidth: 200 }}
    />
  );
}
