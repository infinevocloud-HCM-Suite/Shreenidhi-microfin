import { useContext } from 'react';
import { PreviewContext, type OpenPreviewFn } from './previewContext';

export function useDocumentPreview(): OpenPreviewFn {
  const ctx = useContext(PreviewContext);
  if (!ctx) {
    throw new Error('useDocumentPreview must be used inside PreviewProvider');
  }
  return ctx;
}
