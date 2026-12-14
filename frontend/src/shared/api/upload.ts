import { apiClient, toApiError } from './client';

export type UploadPartValue = File | Blob | string | ReadonlyArray<File | Blob | string>;

export interface UploadFilesOptions {
  onProgress?: (percent: number) => void;
}

/**
 * Sends a multipart/form-data POST through the shared axios client with progress callbacks (0–100)
 * and converts errors into {@link import('./types').ApiError} (T-25 rule 21).
 */
export async function uploadFiles<T>(
  url: string,
  parts: FormData | Record<string, UploadPartValue>,
  options: UploadFilesOptions = {},
): Promise<T> {
  const formData = parts instanceof FormData ? parts : toFormData(parts);
  try {
    const response = await apiClient.post<T>(url, formData, {
      headers: {
        'Content-Type': undefined,
      },
      onUploadProgress: (event) => {
        if (!options.onProgress) return;
        const total = event.total;
        if (!total || total <= 0) {
          options.onProgress(0);
          return;
        }
        const pct = Math.max(0, Math.min(100, Math.round((event.loaded * 100) / total)));
        options.onProgress(pct);
      },
    });
    options.onProgress?.(100);
    return response.data;
  } catch (err) {
    throw toApiError(err);
  }
}

function toFormData(parts: Record<string, UploadPartValue>): FormData {
  const form = new FormData();
  for (const [key, value] of Object.entries(parts)) {
    if (Array.isArray(value)) {
      for (const item of value) {
        form.append(key, item);
      }
    } else {
      form.append(key, value as string | Blob);
    }
  }
  return form;
}
