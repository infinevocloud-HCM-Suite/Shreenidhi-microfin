import { describe, expect, it, vi } from 'vitest';
import type { AxiosAdapter, InternalAxiosRequestConfig } from 'axios';
import { apiClient } from './client';
import { uploadFiles } from './upload';

describe('shared/api/uploadFiles', () => {
  it('reports progress from axios onUploadProgress events and does not fake 100 without events', async () => {
    const originalAdapter = apiClient.defaults.adapter;
    try {
      let emitProgress = true;
      const adapter: AxiosAdapter = async (config: InternalAxiosRequestConfig) => {
        if (emitProgress && config.onUploadProgress) {
          config.onUploadProgress({ loaded: 50, total: 100, bytes: 50, lengthComputable: true });
          config.onUploadProgress({ loaded: 100, total: 100, bytes: 50, lengthComputable: true });
        }
        return {
          data: { ok: true },
          status: 200,
          statusText: 'OK',
          headers: {},
          config,
        };
      };
      apiClient.defaults.adapter = adapter;

      const values: number[] = [];
      const res = await uploadFiles<{ ok: boolean }>(
        '/dev/upload',
        { file: new File(['abc'], 'a.pdf', { type: 'application/pdf' }) },
        { onProgress: (pct) => values.push(pct) },
      );
      expect(res).toEqual({ ok: true });
      expect(values).toEqual([50, 100]);

      emitProgress = false;
      const onProgressSilent = vi.fn();
      await uploadFiles('/dev/upload', new FormData(), { onProgress: onProgressSilent });
      expect(onProgressSilent).not.toHaveBeenCalled();
    } finally {
      apiClient.defaults.adapter = originalAdapter;
    }
  });
});
