import { createContext } from 'react';
import type { PreviewDocument } from './types';

export type OpenPreviewFn = (docs: PreviewDocument[], startIndex?: number) => void;

export const PreviewContext = createContext<OpenPreviewFn | null>(null);
