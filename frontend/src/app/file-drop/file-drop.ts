import { Component, inject, input, output, signal } from '@angular/core';
import { MatDialog } from '@angular/material/dialog';
import { MatSnackBar } from '@angular/material/snack-bar';

function carriesFiles(event: DragEvent): boolean {
  return event.dataTransfer?.types.includes('Files') ?? false;
}

/** Accepts a workbook dropped anywhere on the page. */
@Component({
  selector: 'app-file-drop',
  templateUrl: './file-drop.html',
  styleUrl: './file-drop.scss',
  host: {
    '(window:dragenter)': 'startDrag($event)',
    '(window:dragover)': 'allowDrop($event)',
    '(window:drop)': 'drop($event)',
  },
})
export class FileDrop {
  private readonly dialog = inject(MatDialog);
  private readonly snackBar = inject(MatSnackBar);

  readonly disabled = input.required<boolean>();
  readonly dropped = output<File>();

  protected readonly dragging = signal(false);

  private canImport(): boolean {
    return !this.disabled() && this.dialog.openDialogs.length === 0;
  }

  protected startDrag(event: DragEvent): void {
    if (carriesFiles(event) && this.canImport()) {
      this.dragging.set(true);
    }
  }

  // Without preventDefault here and in drop(), the browser would leave the page to open the file.
  protected allowDrop(event: DragEvent): void {
    if (carriesFiles(event)) {
      event.preventDefault();
      event.dataTransfer!.dropEffect = this.canImport() ? 'copy' : 'none';
    }
  }

  protected drop(event: DragEvent): void {
    if (!carriesFiles(event)) {
      return;
    }
    event.preventDefault();
    this.dragging.set(false);
    if (!this.canImport()) {
      return;
    }
    const files = event.dataTransfer!.files;
    if (files.length !== 1) {
      this.snackBar.open('Drop one file at a time.', undefined, { duration: 6000 });
    } else if (!/\.xlsx?$/i.test(files[0].name)) {
      this.snackBar.open(`${files[0].name} is not an .xlsx or .xls file.`, undefined, {
        duration: 6000,
      });
    } else {
      this.dropped.emit(files[0]);
    }
  }
}
