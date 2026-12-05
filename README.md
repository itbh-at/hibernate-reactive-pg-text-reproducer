# Hibernate Reactive: schema validation rejects PostgreSQL `text` columns

Hibernate Reactive reports a PostgreSQL `text` column with the JDBC type code `0` (`Types#NULL`).
Schema validation (`hibernate.hbm2ddl.auto=validate`) therefore rejects a `String` attribute on a `text` column.
The same validation over JDBC (PgJDBC) passes.

## Versions

| Component          | Version                                               |
|--------------------|-------------------------------------------------------|
| Hibernate Reactive | `5.1.0.CR3` (latest on Maven Central, used by Quarkus 4.0.1) |
| Hibernate ORM      | `8.0.0.CR2` (transitive)                              |
| Vert.x PG client   | `5.2.3`                                               |
| PostgreSQL         | `18.7` (Testcontainers)                               |
| Java               | `25`                                                  |

The profile `hr-5.0` runs the same tests with Hibernate Reactive `5.0.0.Final`. The result is the same.

## Run

Requirements: Java 25 and a container runtime for Testcontainers.

```bash
./mvnw test
```

```bash
./mvnw test -Phr-5.0
```

`mise.toml` pins Java and Maven and configures Testcontainers for a Podman machine
(`DOCKER_HOST`, `TESTCONTAINERS_RYUK_DISABLED=true`). With Docker, `mise.toml` is not needed.

## Test

[`TextColumnSchemaValidationTest`](src/test/java/org/hibernate/reactive/bugs/TextColumnSchemaValidationTest.java)
creates the table `book` twice by SQL:

```sql
create table text_columns.book    (id text primary key,         title text);
create table varchar_columns.book (id varchar(255) primary key, title varchar(255));
```

The entity [`Book`](src/test/java/org/hibernate/reactive/bugs/Book.java) has two `String` attributes.
Each test creates a persistence unit with `hibernate.hbm2ddl.auto=validate` and `hibernate.default_schema` set to one of the two schemas.

| Test                     | Persistence unit             | Schema            | Result |
|--------------------------|------------------------------|-------------------|--------|
| `reactive_textColumn`    | Hibernate Reactive (Vert.x)  | `text_columns`    | fails  |
| `reactive_varcharColumn` | Hibernate Reactive (Vert.x)  | `varchar_columns` | passes |
| `jdbc_textColumn`        | Hibernate ORM (PgJDBC)       | `text_columns`    | passes |

## Expected result

All three tests pass. A `String` attribute on a `text` column is valid, as it is over JDBC.

## Actual result

`reactive_textColumn` fails:

```
org.hibernate.tool.schema.spi.SchemaManagementException: Schema validation: wrong column type encountered in column [id] in table [book]; found [text (Types#NULL)], but expecting [varchar(255) (Types#VARCHAR)]
	at org.hibernate.tool.schema.internal.AbstractSchemaValidator.validateColumnType(AbstractSchemaValidator.java:155)
	...
	at org.hibernate.reactive.provider.service.ReactiveSessionFactoryBuilder.build(ReactiveSessionFactoryBuilder.java:37)
```

```
[ERROR] Tests run: 3, Failures: 1, Errors: 0, Skipped: 0
```

## Cause

[`PostgreSqlReactiveInformationExtractorImpl#dataTypeCode(String)`](https://github.com/hibernate/hibernate-reactive/blob/d5537f8e25187915a32245a8dd8321e18bbe5635/hibernate-reactive-core/src/main/java/org/hibernate/reactive/provider/service/PostgreSqlReactiveInformationExtractorImpl.java#L145-L175)
maps the PostgreSQL type name (`udt_name`) to a JDBC type code.
It knows `bool`, `float4`, `float8`, `int2`, `int4`, `int8`, `timestamptz`, `bytea` and four array types.
Every other type name returns `0` (`Types.NULL`). This includes `text` and `varchar`.
`char` columns are not affected: the query of the extractor renames `bpchar` to `CHAR`, so the type names match.

[`ColumnDefinitions#hasMatchingType`](https://github.com/hibernate/hibernate-orm/blob/19511cf711c4e5e97c5ad9caf8fb51591d165358/hibernate-core/src/main/java/org/hibernate/tool/schema/internal/ColumnDefinitions.java#L33-L55)
in Hibernate ORM accepts a column if one of these checks matches:

1. The type codes are equivalent.
2. The type names are equal. The expected name `varchar(255)` without arguments is `varchar`.
3. `Dialect#resolveSqlTypeDescriptor` resolves the type name and type code to an equivalent type code.

For a `varchar` column, check 2 matches. That is why the control case passes, although the type code is also `0`.
For a `text` column, no check matches: the type code is `0`, and `text` is not `varchar`.

Over JDBC, PgJDBC reports `text` as `Types.VARCHAR`
([`TypeInfoCache`](https://github.com/pgjdbc/pgjdbc/blob/REL42.7.15/pgjdbc/src/main/java/org/postgresql/jdbc/TypeInfoCache.java#L93-L98)),
so check 1 matches.

## Proposed fix

Map `text` and `varchar` to `Types.VARCHAR` in `dataTypeCode`, as PgJDBC does:

```java
case "text":
case "varchar":
    return Types.VARCHAR;
```

## Impact

Production startup without schema validation is not affected.
Quarkus validates the schema in dev mode by default (`quarkus.hibernate-orm.validate-in-dev-mode=true`).
With Hibernate Reactive, this check fails at the first `text` column and stops.
The validation of all other columns and tables is not done.
