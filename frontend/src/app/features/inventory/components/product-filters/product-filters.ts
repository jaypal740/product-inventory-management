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

  /** Follows the filter, but keeps a space at the end while the next word is still to come. */
  protected readonly text = linkedSignal<ProductFilter, string>({
    source: this.filter,
    computation: ({ search }, previous) =>
      previous?.value.trim() === search ? previous.value : search,
  });

  constructor() {
    toObservable(this.text)
      .pipe(debounceTime(250), takeUntilDestroyed())
      .subscribe((text) => {
        if (text.trim() !== this.filter().search) {
          this.apply(this.filter().category);
        }
      });
  }

  protected apply(category: string): void {
    this.filter.set({ search: this.text().trim(), category });
  }

  protected clear(): void {
    this.filter.set({ search: '', category: '' });
  }
}
