import { beforeEach, describe, expect, it, vi } from 'vitest';

const mocks = vi.hoisted(() => ({
  createWorker: vi.fn(),
  getDocument: vi.fn(),
}));

vi.mock('tesseract.js', () => ({ createWorker: mocks.createWorker }));
vi.mock('pdfjs-dist', () => ({
  GlobalWorkerOptions: {},
  getDocument: mocks.getDocument,
}));

import { parseImportedDocument } from '../core/OrionDocumentParser';

describe('Orion document parser integration entry points', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mocks.createWorker.mockResolvedValue({
      recognize: vi.fn().mockResolvedValue({ data: { text: 'Texte OCR local' } }),
      terminate: vi.fn().mockResolvedValue(undefined),
    });
  });

  it('routes image imports to the locally configured Tesseract worker', async () => {
    const result = await parseImportedDocument(
      new File([new Uint8Array([1, 2, 3])], 'document.png', { type: 'image/png' }),
    );
    expect(result).toMatchObject({
      title: 'document.png',
      content: 'Texte OCR local',
      source: 'document-local-import:tesseract-image',
    });
    expect(mocks.createWorker).toHaveBeenCalledWith('eng+fra', 1, expect.objectContaining({
      langPath: '/tessdata',
      workerPath: '/tesseract/worker.min.js',
      corePath: '/tesseract/core',
      gzip: false,
    }));
  });

  it('extracts native text from PDF through the parser entry point without requiring OCR', async () => {
    const destroy = vi.fn().mockResolvedValue(undefined);
    const cleanup = vi.fn();
    mocks.getDocument.mockReturnValue({
      promise: Promise.resolve({
        numPages: 1,
        getPage: vi.fn().mockResolvedValue({
          getTextContent: vi.fn().mockResolvedValue({
            items: [{ str: 'Ce document PDF contient un texte natif exploitable.' }],
          }),
          cleanup,
        }),
        destroy,
      }),
    });

    const result = await parseImportedDocument(
      new File([new Uint8Array([37, 80, 68, 70])], 'document.pdf', { type: 'application/pdf' }),
    );
    expect(result).toMatchObject({
      title: 'document.pdf',
      content: 'Ce document PDF contient un texte natif exploitable.',
      source: 'document-local-import:pdfjs-tesseract',
    });
    expect(mocks.createWorker).not.toHaveBeenCalled();
    expect(cleanup).toHaveBeenCalledOnce();
    expect(destroy).toHaveBeenCalledOnce();
  });

  it('rejects PDFs above the page safety limit and still releases the PDF document', async () => {
    const destroy = vi.fn().mockResolvedValue(undefined);
    mocks.getDocument.mockReturnValue({
      promise: Promise.resolve({ numPages: 81, destroy }),
    });
    await expect(parseImportedDocument(
      new File([new Uint8Array([37, 80, 68, 70])], 'long.pdf', { type: 'application/pdf' }),
    )).rejects.toThrow('limite de 80 pages');
    expect(destroy).toHaveBeenCalledOnce();
  });
});
