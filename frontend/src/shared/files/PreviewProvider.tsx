import { useCallback, useState, type ReactNode } from 'react';
import { DocumentPreviewDialog } from './DocumentPreviewDialog';
import { PreviewContext, type OpenPreviewFn } from './previewContext';
import type { PreviewDocument } from './types';

export function PreviewProvider({ children }: { children: ReactNode }) {
  const [open, setOpen] = useState(false);
  const [docs, setDocs] = useState<PreviewDocument[]>([]);
  const [index, setIndex] = useState(0);

  const openPreview = useCallback<OpenPreviewFn>((nextDocs, startIndex = 0) => {
    if (nextDocs.length === 0) return;
    setDocs(nextDocs);
    setIndex(Math.max(0, Math.min(startIndex, nextDocs.length - 1)));
    setOpen(true);
  }, []);

  function handleClose() {
    setOpen(false);
    setDocs([]);
    setIndex(0);
  }

  return (
    <PreviewContext.Provider value={openPreview}>
      {children}
      <DocumentPreviewDialog
        open={open}
        docs={docs}
        index={index}
        onIndexChange={setIndex}
        onClose={handleClose}
      />
    </PreviewContext.Provider>
  );
}
