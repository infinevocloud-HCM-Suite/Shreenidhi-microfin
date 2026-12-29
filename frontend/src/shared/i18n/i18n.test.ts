import fs from 'node:fs';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import { LANG_STORAGE_KEY, readStoredLanguage } from './index';

function collectLeafKeys(obj: unknown, prefix = ''): Map<string, unknown> {
  const result = new Map<string, unknown>();
  if (!obj || typeof obj !== 'object' || Array.isArray(obj)) {
    return result;
  }
  for (const [key, value] of Object.entries(obj as Record<string, unknown>)) {
    const fullKey = prefix ? `${prefix}.${key}` : key;
    if (value && typeof value === 'object' && !Array.isArray(value)) {
      for (const [childKey, childVal] of collectLeafKeys(value, fullKey)) {
        result.set(childKey, childVal);
      }
    } else {
      result.set(fullKey, value);
    }
  }
  return result;
}

describe('i18n Kannada parity and storage (T-49 FE-U1, FE-U2)', () => {
  it('FE-U1: every key in en/*.json exists in kn/*.json (and vice versa) with non-empty strings', () => {
    const enDir = path.resolve(__dirname, 'en');
    const knDir = path.resolve(__dirname, 'kn');

    const enFiles = fs.readdirSync(enDir).filter((f) => f.endsWith('.json')).sort();
    const knFiles = fs.readdirSync(knDir).filter((f) => f.endsWith('.json')).sort();

    expect(knFiles).toEqual(enFiles);

    for (const file of enFiles) {
      const enJson = JSON.parse(fs.readFileSync(path.join(enDir, file), 'utf8')) as unknown;
      const knJson = JSON.parse(fs.readFileSync(path.join(knDir, file), 'utf8')) as unknown;

      const enKeys = collectLeafKeys(enJson);
      const knKeys = collectLeafKeys(knJson);

      expect([...knKeys.keys()].sort(), `Key mismatch in ${file}`).toEqual([...enKeys.keys()].sort());
      for (const [key, val] of knKeys) {
        expect(typeof val, `${file}:${key} must be a string`).toBe('string');
        expect((val as string).trim().length, `${file}:${key} must not be empty`).toBeGreaterThan(0);
      }
    }
  });

  it('FE-U2: readStoredLanguage accepts en and kn, falls back to en for unknown values', () => {
    const store = new Map<string, string>();
    const storage = { getItem: (key: string) => store.get(key) ?? null };

    expect(readStoredLanguage(storage)).toBe('en');

    store.set(LANG_STORAGE_KEY, 'kn');
    expect(readStoredLanguage(storage)).toBe('kn');

    store.set(LANG_STORAGE_KEY, 'en');
    expect(readStoredLanguage(storage)).toBe('en');

    store.set(LANG_STORAGE_KEY, 'fr');
    expect(readStoredLanguage(storage)).toBe('en');
  });
});
