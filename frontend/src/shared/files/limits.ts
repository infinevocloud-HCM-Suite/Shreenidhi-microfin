export const MAX_IMAGE_INPUT_BYTES = 15 * 1024 * 1024;
export const MAX_IMAGE_STORED_BYTES = 1024 * 1024;
export const MAX_PDF_BYTES = 10 * 1024 * 1024;
export const PRE_SHRINK_THRESHOLD_BYTES = 2 * 1024 * 1024;
export const PRE_SHRINK_MAX_SIDE_PX = 2500;
export const PRE_SHRINK_QUALITY = 0.9;

export const DEFAULT_UPLOAD_ACCEPT =
  '.jpg,.jpeg,.png,.pdf,image/jpeg,image/png,application/pdf';

const IMAGE_EXTENSIONS = new Set(['jpg', 'jpeg', 'png']);
const IMAGE_MIMES = new Set(['image/jpeg', 'image/png']);
const PDF_EXTENSIONS = new Set(['pdf']);
const PDF_MIMES = new Set(['application/pdf']);

export type ClientFileErrorCode = 'type' | 'tooLargeImage' | 'tooLargePdf';

export type ClientFileValidationResult =
  | { ok: true; kind: 'image' | 'pdf' }
  | { ok: false; code: ClientFileErrorCode };

export function fileExtension(name: string): string {
  const dot = name.lastIndexOf('.');
  if (dot < 0 || dot === name.length - 1) return '';
  return name.slice(dot + 1).toLowerCase();
}

export function detectClientKind(file: {
  name: string;
  type: string;
}): 'image' | 'pdf' | null {
  const ext = fileExtension(file.name);
  const mime = file.type.toLowerCase().trim();

  if (PDF_MIMES.has(mime) || (!mime && PDF_EXTENSIONS.has(ext)) || (mime === '' && ext === 'pdf')) {
    return ext && !PDF_EXTENSIONS.has(ext) ? null : 'pdf';
  }
  if (
    IMAGE_MIMES.has(mime) ||
    (!mime && IMAGE_EXTENSIONS.has(ext))
  ) {
    return ext && !IMAGE_EXTENSIONS.has(ext) ? null : 'image';
  }
  return null;
}

export function validateClientFile(file: {
  name: string;
  type: string;
  size: number;
}): ClientFileValidationResult {
  const kind = detectClientKind(file);
  if (!kind) {
    return { ok: false, code: 'type' };
  }
  if (kind === 'pdf' && file.size > MAX_PDF_BYTES) {
    return { ok: false, code: 'tooLargePdf' };
  }
  if (kind === 'image' && file.size > MAX_IMAGE_INPUT_BYTES) {
    return { ok: false, code: 'tooLargeImage' };
  }
  return { ok: true, kind };
}
