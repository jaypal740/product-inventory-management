import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import {
  ProductQuery,
  ProductFilter,
  ProductPage,
  InventorySummary,
  ImportResult,
} from '../models/inventory';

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
