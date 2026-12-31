import { DatePipe, DecimalPipe, formatNumber } from '@angular/common';
import { Component, inject } from '@angular/core';
import { MatButton } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule } from '@angular/material/dialog';
import { ImportResult } from '../../models/inventory';

const ROW_LIMIT = 200;

export interface ImportReportData {
  fileName: string;
  /** What went wrong with the file as a whole, or the outcome of its rows. */
  outcome: string | ImportResult;
}

@Component({
  selector: 'app-import-report',
  imports: [DatePipe, DecimalPipe, MatButton, MatDialogModule],
  templateUrl: './import-report.html',
  styleUrl: './import-report.scss',
})
export class ImportReport {
  protected readonly data = inject<ImportReportData>(MAT_DIALOG_DATA);
  protected readonly failure = typeof this.data.outcome === 'string' ? this.data.outcome : null;
  protected readonly result = typeof this.data.outcome === 'string' ? null : this.data.outcome;
  protected readonly title = this.result ? describeOutcome(this.result) : 'Import failed';
  protected readonly shownErrors = this.result?.errors.slice(0, ROW_LIMIT) ?? [];
  protected readonly shownKnown = this.result?.alreadyImported.slice(0, ROW_LIMIT) ?? [];
}

export function describeOutcome(result: ImportResult): string {
  const known = result.alreadyImported.length;
  if (known === result.totalRows) {
    return known === 1
      ? 'Nothing new. The only row is already in the inventory.'
      : `Nothing new. All ${count(known)} rows are already in the inventory.`;
  }
  const parts = [`${count(result.imported)} ${result.imported === 1 ? 'row' : 'rows'} imported`];
  if (result.rejected) {
    parts.push(`${count(result.rejected)} rejected`);
  }
  if (known) {
    parts.push(`${count(known)} already in the inventory`);
  }
  return parts.join(', ');
}

function count(value: number): string {
  return formatNumber(value, 'en-US');
}
