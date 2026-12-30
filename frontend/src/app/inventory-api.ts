import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

export type ProductSortField =
  'sku' | 'name' | 'category' | 'purchaseDate' | 'unitPrice' | 'quantity' | 'stockAgeDays';

export interface ProductQuery {
  page: number;
  size: number;
  sort: ProductSortField;
  direction: 'asc' | 'desc';
}

/** An empty search or category matches everything. */
export interface ProductFilter {
  search: string;
  category: string;
}

export interface Product {
  id: number;
  sku: string;
  name: string;
  category: string;
  /** Calendar date, yyyy-MM-dd. */
  purchaseDate: string;
  unitPrice: number;
  quantity: number;
  stockAgeDays: number;
}

export interface ProductPage {
  content: Product[];
  page: { size: number; number: number; totalElements: number; totalPages: number };
}

export interface InventorySummary {
  productCount: number;
  entryCount: number;
  inventoryValue: number;
  averageStockAgeDays: number | null;
}

export interface RowError {
  row: number;
  column: string;
  message: string;
}

export interface KnownRow {
  row: number;
  sku: string;
  purchaseDate: string;
}

export interface ImportResult {
  totalRows: number;
  imported: number;
  rejected: number;
  /** Rows stored by an earlier import. They are not counted as rejected. */
  alreadyImported: KnownRow[];
  errors: RowError[];
}

@Injectable({ providedIn: 'root' })
export class InventoryApi {
  private readonly http = inject(HttpClient);

  products(
    { page, size, sort, direction }: ProductQuery,
    { search, category }: ProductFilter,
  ): Observable<ProductPage> {
    return this.http.get<ProductPage>('/api/products', {
      params: { page, size, sort: `${sort},${direction}`, search, category },
    });
  }

  categories(): Observable<string[]> {
    return this.http.get<string[]>('/api/products/categories');
  }

  summary(): Observable<InventorySummary> {
    return this.http.get<InventorySummary>('/api/products/summary');
  }

  importFile(file: File): Observable<ImportResult> {
    const body = new FormData();
    body.append('file', file);
    return this.http.post<ImportResult>('/api/imports', body);
  }
}

/** The server may have finished the request even though no answer of its own arrived. */
export function isResponseLost(error: unknown): boolean {
  return error instanceof HttpErrorResponse && [0, 502, 504].includes(error.status);
}

export function describeFailure(error: unknown): string {
  if (!(error instanceof HttpErrorResponse)) {
    return 'The request failed.';
  }
  if (error.status === 0) {
    return 'Cannot reach the server. Check your connection and try again.';
  }
  const problem = error.error as { detail?: unknown } | null;
  if (typeof problem?.detail === 'string') {
    return problem.detail;
  }
  switch (error.status) {
    case 413:
      return 'The file is too large to upload.';
    case 502:
      return 'The server is not responding (502). Try again in a moment.';
    case 504:
      return 'The server took too long to respond (504).';
    default:
      return `The request failed with status ${error.status}.`;
  }
}
