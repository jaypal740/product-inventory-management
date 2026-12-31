import { DatePipe, DecimalPipe, formatNumber } from '@angular/common';
import { Component, inject } from '@angular/core';
import { MatButton } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule } from '@angular/material/dialog';
import { ImportResult } from '../../models/inventory';

const REPORT_ROW_LIMIT = 200;

export interface ImportReportData {
  fileName: string;
  /** File-level failure or row-level results. */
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
  protected readonly displayedErrors = this.result?.errors.slice(0, REPORT_ROW_LIMIT) ?? [];
  protected readonly displayedExistingRows =
    this.result?.alreadyImported.slice(0, REPORT_ROW_LIMIT) ?? [];
}

export function describeOutcome(result: ImportResult): string {
  const existingRowCount = result.alreadyImported.length;
  if (existingRowCount === result.totalRows) {
    return existingRowCount === 1
      ? 'Nothing new. The only row is already in the inventory.'
      : `Nothing new. All ${formatCount(existingRowCount)} rows are already in the inventory.`;
  }
  const parts = [
    `${formatCount(result.imported)} ${result.imported === 1 ? 'row' : 'rows'} imported`,
  ];
  if (result.rejected) {
    parts.push(`${formatCount(result.rejected)} rejected`);
  }
  if (existingRowCount) {
    parts.push(`${formatCount(existingRowCount)} already in the inventory`);
  }
  return parts.join(', ');
}

function formatCount(value: number): string {
  return formatNumber(value, 'en-US');
}
