import { validateWorkbook } from './validate-workbook';

describe('validateWorkbook', () => {
  it('accepts a workbook exactly at the upload limit', () => {
    const file = new File([new Uint8Array(10 * 1024 * 1024)], 'stock.XLSX');
    expect(validateWorkbook(file)).toBeNull();
  });

  it('accepts legacy Excel files', () => {
    expect(validateWorkbook(new File(['x'], 'stock.xls'))).toBeNull();
  });
});
