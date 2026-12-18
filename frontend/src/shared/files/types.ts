export interface FileViewLink {
  url: string;
  fileName: string;
  contentType: string;
  expiresAt?: string;
}

export interface PreviewDocument {
  id: string | number;
  fileName: string;
  contentType: string;
  getLink: () => Promise<FileViewLink>;
}

export type ExistingFile = PreviewDocument;

export function toRelativeApiPath(url: string): string | null {
  if (!url.startsWith('/')) return null;
  if (url === '/api') return '/';
  if (url.startsWith('/api/')) return url.slice(4);
  return url;
}
