package inventory.repository;

import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

import inventory.dto.ImportResult.KnownRow;
import inventory.dto.ProductEntry;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ImportRepository {

    private final JdbcClient jdbc;

    ImportRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Returns the rows that were not inserted because an earlier import stored them.
     */
    public List<KnownRow> insertNew(List<ProductEntry> entries) {
        if (entries.isEmpty()) {
            return List.of();
        }
        int[] inserted = jdbc.sql("""
                INSERT INTO product (sku, name, category, purchase_date, unit_price, quantity)
                VALUES (:sku, :name, :category, :purchaseDate, :unitPrice, :quantity)
                ON CONFLICT (sku, purchase_date) DO NOTHING
                """).batch().entries(entries).update();

        return IntStream.range(0, inserted.length)
                .filter(i -> inserted[i] == 0)
                .mapToObj(entries::get)
                .map(entry -> new KnownRow(entry.row(), entry.sku(), entry.purchaseDate()))
                .sorted(Comparator.comparingInt(KnownRow::row))
                .toList();
    }
}
