const MAX_WORKBOOK_BYTES = 10 * 1024 * 1024;

export function validateWorkbook(file: File): string | null {
  if (!/\.xlsx?$/i.test(file.name)) {
    return file.name + ' is not an .xlsx or .xls file.';
  }
  if (file.size === 0) return file.name + ' is empty.';
  if (file.size > MAX_WORKBOOK_BYTES) return 'Choose a workbook of 10 MB or less.';
  return null;
}
