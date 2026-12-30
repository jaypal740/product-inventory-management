import { Component, computed, input, output } from '@angular/core';
import { MatButton } from '@angular/material/button';
import { ImportResult } from '../inventory-api';

const ERROR_LIMIT = 200;

@Component({
  selector: 'app-import-result',
  imports: [MatButton],
  templateUrl: './import-result.html',
  styleUrl: './import-result.scss',
})
export class ImportResultPanel {
  readonly result = input.required<ImportResult | null>();
  readonly dismissed = output();

  protected readonly counts = computed(() => {
    const result = this.result();
    if (!result) {
      return '';
    }
    const rows = result.imported === 1 ? 'row' : 'rows';
    return `${result.imported} ${rows} imported, ${result.rejected} rejected`;
  });

  protected readonly shownErrors = computed(
    () => this.result()?.errors.slice(0, ERROR_LIMIT) ?? [],
  );
}
