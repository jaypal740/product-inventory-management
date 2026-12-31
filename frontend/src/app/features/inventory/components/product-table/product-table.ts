import { CurrencyPipe, DatePipe, DecimalPipe } from '@angular/common';
import { Component, input, model } from '@angular/core';
import { MatPaginator, MatPaginatorIntl, PageEvent } from '@angular/material/paginator';
import { MatSort, MatSortHeader, Sort } from '@angular/material/sort';
import { MatTableModule } from '@angular/material/table';
import { ProductPage, ProductQuery, ProductSortField } from '../../models/inventory';
import { paginatorLabels } from './paginator-labels';

@Component({
  selector: 'app-product-table',
  imports: [
    CurrencyPipe,
    DatePipe,
    DecimalPipe,
    MatPaginator,
    MatSort,
    MatSortHeader,
    MatTableModule,
  ],
  providers: [{ provide: MatPaginatorIntl, useFactory: paginatorLabels }],
  templateUrl: './product-table.html',
  styleUrl: './product-table.scss',
})
export class ProductTable {
  readonly page = input.required<ProductPage>();
  readonly loading = input.required<boolean>();
  readonly query = model.required<ProductQuery>();

  protected readonly columns: ProductSortField[] = [
    'sku',
    'name',
    'category',
    'purchaseDate',
    'unitPrice',
    'quantity',
    'stockAgeDays',
  ];

  protected changeSort({ active, direction }: Sort): void {
    this.query.update((query) => ({
      ...query,
      page: 0,
      sort: active as ProductSortField,
      direction: direction || 'asc',
    }));
  }

  protected changePage({ pageIndex, pageSize }: PageEvent): void {
    this.query.update((query) => ({ ...query, page: pageIndex, size: pageSize }));
  }
}
