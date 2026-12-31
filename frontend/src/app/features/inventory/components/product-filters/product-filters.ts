import { Component, input, linkedSignal, model } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { MatButton } from '@angular/material/button';
import { MatFormField } from '@angular/material/form-field';
import { MatInput } from '@angular/material/input';
import { MatOption, MatSelect } from '@angular/material/select';
import { debounceTime } from 'rxjs';
import { ProductFilter } from '../../models/inventory';

@Component({
  selector: 'app-product-filters',
  imports: [MatButton, MatFormField, MatInput, MatOption, MatSelect],
  templateUrl: './product-filters.html',
  styleUrl: './product-filters.scss',
  host: { role: 'search' },
})
export class ProductFilters {
  readonly categories = input.required<string[]>();
  readonly filter = model.required<ProductFilter>();

  // Preserve trailing spaces while the user types a multi-word search.
  protected readonly searchText = linkedSignal<ProductFilter, string>({
    source: this.filter,
    computation: ({ search }, previous) =>
      previous?.value.trim() === search ? previous.value : search,
  });

  constructor() {
    toObservable(this.searchText)
      .pipe(debounceTime(250), takeUntilDestroyed())
      .subscribe((searchText) => {
        if (searchText.trim() !== this.filter().search) {
          this.applyFilters(this.filter().category);
        }
      });
  }

  protected applyFilters(category: string): void {
    this.filter.set({ search: this.searchText().trim(), category });
  }

  protected clearFilters(): void {
    this.filter.set({ search: '', category: '' });
  }
}
