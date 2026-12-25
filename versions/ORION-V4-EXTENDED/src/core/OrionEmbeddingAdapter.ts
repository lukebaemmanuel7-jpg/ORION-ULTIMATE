import { OrionApiAdapter } from './OrionApiAdapter';

/**
 * Optional local embedding adapter. Returns null when the model/runtime is
 * unavailable so CORE can retain deterministic lexical retrieval.
 */
export class OrionEmbeddingAdapter {
  private readonly api: OrionApiAdapter;
  private readonly cache = new Map<string, number[]>();

  constructor(tokenProvider: () => string) {
    this.api = new OrionApiAdapter({ tokenProvider });
  }

  async embed(texts: string[]): Promise<number[][] | null> {
    const bounded = texts.slice(0, 16).map((text) => text.trim().slice(0, 8192));
    if (!bounded.length || bounded.some((text) => !text)) return null;

    const missing: string[] = [];
    const missingIndexes: number[] = [];
    const vectors: Array<number[] | null> = bounded.map((text, index) => {
      const cached = this.cache.get(text);
      if (cached) return cached;
      missing.push(text);
      missingIndexes.push(index);
      return null;
    });

    if (missing.length) {
      const result = await this.api.createEmbeddings(missing, 12000);
      if (!result.ok) return null;
      result.data.forEach((vector, index) => {
        const text = missing[index];
        this.cache.set(text, vector);
        vectors[missingIndexes[index]] = vector;
      });
      while (this.cache.size > 256) {
        const first = this.cache.keys().next().value;
        if (first === undefined) break;
        this.cache.delete(first);
      }
    }

    if (vectors.some((vector) => !vector)) return null;
    return vectors as number[][];
  }

  clearCache(): void {
    this.cache.clear();
  }
}
