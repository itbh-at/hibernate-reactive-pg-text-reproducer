# Schema validation fails for PostgreSQL `text` columns: type code is `Types#NULL`

## Description

With Hibernate Reactive and PostgreSQL, schema validation rejects a `String` attribute on a `text` column.
The same mapping passes the validation over JDBC (PgJDBC).

```
org.hibernate.tool.schema.spi.SchemaManagementException: Schema validation: wrong column type encountered in column [id] in table [book]; found [text (Types#NULL)], but expecting [varchar(255) (Types#VARCHAR)]
```

Versions: Hibernate Reactive `5.1.0.CR3` and `5.0.0.Final`, Hibernate ORM `8.0.0.CR2`, Vert.x `5.2.3`, PostgreSQL `18.7`.

## Reproducer

https://github.com/itbh-at/hibernate-reactive-pg-text-reproducer

```bash
./mvnw test
```

The test creates the table by SQL:

```sql
create table book (id text primary key, title text);
```

```java
@Entity
@Table(name = "book")
public class Book {
    @Id
    String id;
    String title;
}
```

It starts the persistence unit with `hibernate.hbm2ddl.auto=validate`.

| Test                     | Connection                  | Column type    | Result |
|--------------------------|-----------------------------|----------------|--------|
| `reactive_textColumn`    | Hibernate Reactive (Vert.x) | `text`         | fails  |
| `reactive_varcharColumn` | Hibernate Reactive (Vert.x) | `varchar(255)` | passes |
| `jdbc_textColumn`        | Hibernate ORM (PgJDBC)      | `text`         | passes |

## Cause

`PostgreSqlReactiveInformationExtractorImpl#dataTypeCode(String)` returns `0` (`Types.NULL`) for every type name that is not in its list.
`text`, `varchar` and `bpchar` are not in the list:

https://github.com/hibernate/hibernate-reactive/blob/d5537f8e25187915a32245a8dd8321e18bbe5635/hibernate-reactive-core/src/main/java/org/hibernate/reactive/provider/service/PostgreSqlReactiveInformationExtractorImpl.java#L145-L175

`ColumnDefinitions#hasMatchingType` in Hibernate ORM compares the type codes, then the type names.
For `varchar(255)` the type names match, so the control case passes.
For `text`, neither the type code (`0`) nor the type name matches.
Over JDBC, PgJDBC reports `text` as `Types.VARCHAR`, so the type codes match.

## Proposed fix

Map the character types as PgJDBC does:

```java
case "text":
case "varchar":
    return Types.VARCHAR;
case "bpchar":
    return Types.CHAR;
```

I can open a pull request with this change and a test.

## Impact

Quarkus validates the schema in dev mode by default (`quarkus.hibernate-orm.validate-in-dev-mode`).
With Hibernate Reactive and `text` columns, this check fails at the first `text` column.
The other columns and tables are not validated.
