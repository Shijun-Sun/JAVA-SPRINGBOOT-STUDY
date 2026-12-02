package com.study.lab.replication.item;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class ItemRepository {

    private final JdbcTemplate jdbc;

    public ItemRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long insert(String name, int stock) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO item (name, stock) VALUES (?, ?)", Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, name);
            ps.setInt(2, stock);
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    public Optional<Item> findById(long id) {
        List<Item> rows = jdbc.query("SELECT id, name, stock FROM item WHERE id = ?",
                (rs, i) -> new Item(rs.getLong("id"), rs.getString("name"), rs.getInt("stock")), id);
        return rows.stream().findFirst();
    }

    /** 当前这条连接连到的是哪台 MySQL：server_id 1 = 主库，2 = 从库。 */
    public Map<String, Object> whoAmI() {
        return jdbc.queryForMap("SELECT @@server_id AS serverId, @@read_only AS readOnly");
    }
}
