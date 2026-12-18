import {
  PRE_SHRINK_MAX_SIDE_PX,
  PRE_SHRINK_QUALITY,
  PRE_SHRINK_THRESHOLD_BYTES,
  detectClientKind,
} from './limits';

export function needsPreShrink(
  sizeBytes: number,
  width: number,
  height: number,
  isImage: boolean,
): boolean {
  if (!isImage) return false;
  return sizeBytes > PRE_SHRINK_THRESHOLD_BYTES || Math.max(width, height) > PRE_SHRINK_MAX_SIDE_PX;
}

export function computeScaledDimensions(
  width: number,
  height: number,
  maxSide: number = PRE_SHRINK_MAX_SIDE_PX,
): { width: number; height: number } {
  const longest = Math.max(width, height);
  if (longest <= 0 || longest <= maxSide) {
    return { width, height };
  }
  const scale = maxSide / longest;
  return {
    width: Math.max(1, Math.round(width * scale)),
    height: Math.max(1, Math.round(height * scale)),
  };
}

export function toJpgFileName(originalName: string): string {
  const trimmed = originalName.trim();
  const dot = trimmed.lastIndexOf('.');
  const base = dot > 0 ? trimmed.slice(0, dot) : trimmed || 'file';
  return `${base}.jpg`;
}

/**
 * Lightly pre-shrinks JPEG/PNG images larger than 2 MB or 2500 px in the browser to save mobile bandwidth.
 * Returns the original file unmodified if it does not exceed thresholds, decoding fails, or the JPEG result
 * is not smaller than the original (T-25 rule 20). PDFs are returned immediately untouched.
 */
export async function preShrinkImage(file: File): Promise<File> {
  if (detectClientKind(file) !== 'image') {
    return file;
  }
  if (typeof createImageBitmap !== 'function' || typeof document === 'undefined') {
    return file;
  }

  let bitmap: ImageBitmap | null = null;
  try {
    bitmap = await createImageBitmap(file, { imageOrientation: 'from-image' });
    if (!needsPreShrink(file.size, bitmap.width, bitmap.height, true)) {
      return file;
    }

    const target = computeScaledDimensions(bitmap.width, bitmap.height, PRE_SHRINK_MAX_SIDE_PX);
    const canvas = document.createElement('canvas');
    canvas.width = target.width;
    canvas.height = target.height;
    const ctx = canvas.getContext('2d');
    if (!ctx) {
      return file;
    }

    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, target.width, target.height);
    ctx.drawImage(bitmap, 0, 0, target.width, target.height);

    const blob = await new Promise<Blob | null>((resolve) =>
      canvas.toBlob(resolve, 'image/jpeg', PRE_SHRINK_QUALITY),
    );
    if (!blob || blob.size >= file.size) {
      return file;
    }

    return new File([blob], toJpgFileName(file.name), {
      type: 'image/jpeg',
      lastModified: file.lastModified,
    });
  } catch {
    return file;
  } finally {
    bitmap?.close();
  }
}
