import { Component, inject, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { MatButton } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatMenuModule, MatMenuTrigger } from '@angular/material/menu';
import { MatSnackBar } from '@angular/material/snack-bar';
import { map, timer } from 'rxjs';
import { FileDrop } from './components/file-drop/file-drop';
import {
  ImportReport,
  ImportReportData,
  describeOutcome,
} from './components/import-report/import-report';
import { ProductFilters } from './components/product-filters/product-filters';
import { ProductTable } from './components/product-table/product-table';
import { SummaryCard } from './components/summary-card/summary-card';

import { InventoryState } from './services/inventory-state';
import { describeFailure, isResponseLost } from '../../core/http/http-error';
import { validateWorkbook } from './validate-workbook';

declare const SHARED_DEMO: boolean;

const NOTIFICATION_DURATION_MS = 6000;

@Component({
  selector: 'app-inventory',
  providers: [InventoryState],
  imports: [MatButton, MatMenuModule, FileDrop, ProductFilters, ProductTable, SummaryCard],
  templateUrl: './inventory.html',
  styleUrl: './inventory.scss',
})
export class Inventory {
  protected readonly state = inject(InventoryState);
  private readonly dialog = inject(MatDialog);
  private readonly snackBar = inject(MatSnackBar);
  private readonly samplesMenu = viewChild.required(MatMenuTrigger);

  protected readonly sharedDemo = SHARED_DEMO;
  protected readonly loadingSlowly = toSignal(timer(5000).pipe(map(() => true)), {
    initialValue: false,
  });

  private openReport(data: ImportReportData): void {
    this.dialog.open<ImportReport, ImportReportData>(ImportReport, {
      data,
      width: '46rem',
      maxWidth: 'calc(100vw - 2rem)',
      autoFocus: 'first-heading',
    });
  }

  // The dialog returns focus to this button. The one in the empty state is gone by then, and Safari
  // does not focus a button that is clicked.
  protected chooseFile(returnFocusTo: MatButton, input: HTMLInputElement): void {
    returnFocusTo.focus();
    input.click();
  }

  protected importFrom(input: HTMLInputElement): void {
    const file = input.files?.[0];
    // Without this, choosing the same file again fires no change event.
    input.value = '';
    if (file) {
      this.importFile(file);
    }
  }

  protected importFile(file: File): void {
    // A file can be dropped while the menu is open, which would then cover the report.
    this.samplesMenu().closeMenu();
    this.snackBar.dismiss();
    if (this.state.importing()) return;
    const failureMessage = validateWorkbook(file);
    if (failureMessage) {
      this.snackBar.open(failureMessage, undefined, { duration: NOTIFICATION_DURATION_MS });
      return;
    }
    this.state.importFile(file).subscribe({
      next: (result) => {
        if (result.imported === result.totalRows) {
          this.snackBar.open(`${file.name}: ${describeOutcome(result)}`, undefined, {
            duration: NOTIFICATION_DURATION_MS,
          });
        } else {
          this.openReport({ fileName: file.name, outcome: result });
        }
      },
      error: (error: unknown) => {
        let failure = describeFailure(error);
        if (isResponseLost(error)) {
          failure +=
            ' The file may still have been imported, so check the table before importing it again.';
        }
        this.openReport({ fileName: file.name, outcome: failure });
      },
    });
  }
}
