package org.labkey.api.basestudy.query;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.apache.logging.log4j.Logger;
import org.labkey.api.collections.CaseInsensitiveHashSet;
import org.labkey.api.data.AbstractTableInfo;
import org.labkey.api.data.BaseColumnInfo;
import org.labkey.api.data.ColumnInfo;
import org.labkey.api.data.Container;
import org.labkey.api.data.TableInfo;
import org.labkey.api.data.WrappedColumn;
import org.labkey.api.ldk.table.AbstractTableCustomizer;
import org.labkey.api.query.FieldKey;
import org.labkey.api.query.LookupForeignKey;
import org.labkey.api.query.QueryDefinition;
import org.labkey.api.query.QueryException;
import org.labkey.api.query.QueryForeignKey;
import org.labkey.api.query.QueryService;
import org.labkey.api.query.UserSchema;
import org.labkey.api.security.User;
import org.labkey.api.util.logging.LogHelper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

abstract public class AbstractStudiesCustomizer extends AbstractTableCustomizer
{
    protected static final Logger _log = LogHelper.getLogger(AbstractStudiesCustomizer.class, "Table customization for studies modules");

    public static final String ID_COL = "Id";
    public static final String DATE_COL = "Date";

    protected ColumnInfo getPkCol(TableInfo ti)
    {
        Set<String> pks = new CaseInsensitiveHashSet(ti.getPkColumnNames());
        if (pks.size() == 1)
        {
            return ti.getColumn(pks.iterator().next());
        }
        else if (pks.contains("lsid"))
        {
            return ti.getColumn("lsid");
        }
        else if (pks.contains("objectId"))
        {
            return ti.getColumn("objectId");
        }
        else if (pks.contains("Id"))
        {
            return ti.getColumn("Id");
        }
        else if (pks.contains("subjectId"))
        {
            return ti.getColumn("subjectId");
        }

        return null;
    }

    protected void appendAgeAtTimeCol(UserSchema demographicsSchema, AbstractTableInfo ds, final String subjectColName, final String dateColName)
    {
        String name = "ageAtTime";
        if (ds.getColumn(name, false) != null)
            return;

        final ColumnInfo pkCol = getPkCol(ds);
        if (pkCol == null)
            return;

        final ColumnInfo idCol = ds.getColumn(subjectColName);
        if (idCol == null)
            return;

        if (ds.getColumn(dateColName) == null)
            return;

        final String targetSchemaName = ds.getUserSchema().getName();
        final Container targetSchemaContainer = ds.getUserSchema().getContainer();
        final User u = ds.getUserSchema().getUser();
        final String schemaName = ds.getPublicSchemaName();
        final String queryName = ds.getName();
        final String demographicsPath = demographicsSchema.getContainer().getPath();

        WrappedColumn col = new WrappedColumn(pkCol, name);
        col.setLabel("Age At Time");
        col.setReadOnly(true);
        col.setIsUnselectable(true);
        col.setUserEditable(false);
        col.setFk(new LookupForeignKey(){
            @Override
            public TableInfo getLookupTableInfo()
            {
                String name = queryName + "_ageAtTime";
                UserSchema targetSchema = ds.getUserSchema().getDefaultSchema().getUserSchema(targetSchemaName);
                QueryDefinition qd = QueryService.get().createQueryDef(u, targetSchemaContainer, targetSchema, name);
                qd.setSql("SELECT\n" +
                        "c." + pkCol.getFieldKey().toSQLString() + ",\n" +
                        "\n" +
                        "CAST(\n" +
                        "CASE\n" +
                        "WHEN d.birth is null or c." + dateColName + " is null\n" +
                        "  THEN null\n" +
                        "WHEN (d.death IS NOT NULL AND d.death < c." + dateColName + ") THEN\n" +
                        " ROUND(CONVERT(age_in_months(d.birth, d.death), DOUBLE) / 12, 1)\n" +
                        "ELSE\n" +
                        "  ROUND(CONVERT(age_in_months(d.birth, CAST(c." + dateColName + " as DATE)), DOUBLE) / 12, 1)\n" +
                        "END AS float) as AgeAtTime,\n" +
                        "\n" +

                        "CAST(\n" +
                        "CASE\n" +
                        "WHEN d.birth is null or c." + dateColName + " is null\n" +
                        "  THEN null\n" +
                        "WHEN (d.death IS NOT NULL AND d.death < c." + dateColName + ") THEN\n" +
                        " floor(age(d.birth, d.death))\n" +
                        "ELSE\n" +
                        "  floor(age(d.birth, CAST(c." + dateColName + " as DATE)))\n" +
                        "END AS float) as AgeAtTimeYearsRounded,\n" +
                        "\n" +
                        "CAST(\n" +
                        "CASE\n" +
                        "WHEN d.birth is null or c." + dateColName + " is null\n" +
                        "  THEN null\n" +
                        "WHEN (d.death IS NOT NULL AND d.death < c." + dateColName + ") THEN\n" +
                        "  CONVERT(TIMESTAMPDIFF('SQL_TSI_DAY',d.birth, d.death), INTEGER)\n" +
                        "ELSE\n" +
                        "  CONVERT(TIMESTAMPDIFF('SQL_TSI_DAY',d.birth, CAST(c." + dateColName + " AS DATE)), INTEGER)\n" +
                        "END AS float) as AgeAtTimeDays,\n" +
                        "\n" +
                        "CAST(\n" +
                        "CASE\n" +
                        "WHEN d.birth is null or c." + dateColName + " is null\n" +
                        "  THEN null\n" +
                        "WHEN (d.death IS NOT NULL AND d.death < c." + dateColName + ") THEN\n" +
                        "  CONVERT(age_in_months(d.birth, d.death), INTEGER)\n" +
                        "ELSE\n" +
                        "  CONVERT(age_in_months(d.birth, CAST(c." + dateColName + " AS DATE)), INTEGER)\n" +
                        "END AS float) as AgeAtTimeMonths,\n" +
                        "FROM \"" + schemaName + "\".\"" + queryName + "\" c " +
                        "LEFT JOIN \"" + demographicsPath + "\".study.demographics d ON (d.Id = c." + idCol.getFieldKey().toSQLString() + ")"
                );
                qd.setIsTemporary(true);

                List<QueryException> errors = new ArrayList<>();
                TableInfo ti = qd.getTable(errors, true);
                if (!errors.isEmpty())
                {
                    _log.warn("Error creating age at time lookup table for: " + schemaName + "." + queryName + " in container: " + targetSchema.getContainer().getPath());
                    for (QueryException e : errors)
                    {
                        _log.warn(e.getMessage(), e);
                    }
                }

                if (ti != null)
                {
                    ((BaseColumnInfo)ti.getColumn(pkCol.getName())).setHidden(true);
                    ((BaseColumnInfo)ti.getColumn(pkCol.getName())).setKeyField(true);

                    ((BaseColumnInfo)ti.getColumn("AgeAtTime")).setLabel("Age At Time (Years)");
                    ((BaseColumnInfo)ti.getColumn("AgeAtTimeDays")).setLabel("Age At Time (Days)");
                    ((BaseColumnInfo)ti.getColumn("AgeAtTimeMonths")).setLabel("Age At Time (Months)");
                    ((BaseColumnInfo)ti.getColumn("AgeAtTimeYearsRounded")).setLabel("Age At Time (Years, Rounded)");
                }

                return ti;
            }
        });

        ds.addColumn(col);
    }

    protected BaseColumnInfo getWrappedIdCol(UserSchema targetQueryUserSchema, String targetQueryName, AbstractTableInfo demographicsTable, String colName)
    {
        WrappedColumn col = new WrappedColumn(demographicsTable.getColumn(ID_COL), colName);
        col.setReadOnly(true);
        col.setIsUnselectable(true);
        col.setUserEditable(false);
        col.setFk(new QueryForeignKey(demographicsTable.getUserSchema(), null, targetQueryUserSchema, null, targetQueryName, ID_COL, ID_COL));

        return col;
    }

    protected void addNumericValuesTrigger(AbstractTableInfo ati)
    {
        // This behavior conflicts with ViralLoadsTriggerFactory
        if ("viralLoads".equalsIgnoreCase(ati.getName()))
        {
            return;
        }

        List<NumericValuesTrigger.StringTransformer> stringTransformers = new ArrayList<>();
        if ("immunizations".equalsIgnoreCase(ati.getName()))
        {
            stringTransformers.add((ti, row, stringValue, propName, errors) -> {
                if ("quantity".equalsIgnoreCase(propName) & ("Supernatant".equalsIgnoreCase(stringValue) | "Supernatent".equalsIgnoreCase(stringValue)))
                {
                    row.put("quantity", null);
                    String comments = row.get("comments") == null ? null : StringUtils.trimToNull(String.valueOf(row.get("comments")));
                    comments = (comments == null ? "" : comments + ", ") + "Quantity: Supernatant";
                    row.put("comments", comments);

                    return true;
                }

                return false;
            });

            final Set<String> KNOWN_UNITS = new CaseInsensitiveHashSet("ug", "units");
            final Pattern UNIT_REGEX = Pattern.compile("^\\d+(\\.\\d+)?([a-zA-Z ]+)$");
            stringTransformers.add((ti, row, stringValue, propName, errors) -> {
                if ("quantity".equalsIgnoreCase(propName))
                {
                    if (StringUtils.trimToNull(stringValue) == null)
                    {
                        _log.error("SivStudiesCustomizer / Unit parsing failed for: {}. A null/empty value was provided, but this should be caught upstream", stringValue);
                        return false;
                    }

                    final Matcher matcher = UNIT_REGEX.matcher(stringValue);
                    if (matcher.find())
                    {
                        String stringPart = matcher.group(2);
                        if (stringPart == null)
                        {
                            _log.error("SivStudiesCustomizer / Unit parsing failed for: {}. stringPart was null", stringValue);
                            return false;
                        }

                        String numericPart = stringValue.replace(stringPart, "");
                        stringPart = StringUtils.trimToNull(stringPart);

                        if (!NumberUtils.isCreatable(numericPart))
                        {
                            _log.error("SivStudiesCustomizer / Unit parsing failed for: {}. Value was not numeric", stringValue);
                            return false;
                        }

                        row.put("quantity", numericPart);
                        if (KNOWN_UNITS.contains(stringPart))
                        {
                            row.put("quantity_units", stringPart);
                        }
                        else
                        {
                            _log.error("SivStudiesCustomizer / Unit parsing encountered unknown parsed string: {}", stringValue);
                            String comments = row.get("comments") == null ? null : StringUtils.trimToNull(String.valueOf(row.get("comments")));
                            comments = (comments == null ? "" : comments + ", ") + "Original quantity: " + stringValue;
                            row.put("comments", comments);
                        }

                        return true;
                    }
                }

                return false;
            });
        }

        ati.addTriggerFactory(new NumericValuesTrigger.Factory(stringTransformers));
    }

    protected void appendChallengeColumns(AbstractTableInfo targetTable, final String subjectColName, final String dateColName, final String fieldName, final String fieldLabel, final String eventType, final String eventTypeShort)
    {
        if (targetTable.getColumn(fieldName, false) != null)
            return;

        final ColumnInfo pkCol = getPkCol(targetTable);
        if (pkCol == null)
            return;

        final ColumnInfo idCol = targetTable.getColumn(subjectColName);
        if (idCol == null)
            return;

        final ColumnInfo dateCol = targetTable.getColumn(dateColName);
        if (dateCol == null)
            return;

        final String targetSchemaName = targetTable.getUserSchema().getName();
        final Container targetSchemaContainer = targetTable.getUserSchema().getContainer();
        final User u = targetTable.getUserSchema().getUser();
        final String schemaName = targetTable.getPublicSchemaName();
        final String queryName = targetTable.getName();

        WrappedColumn col = new WrappedColumn(pkCol, fieldName);
        col.setLabel(fieldLabel);
        col.setReadOnly(true);
        col.setIsUnselectable(true);
        col.setUserEditable(false);
        col.setFk(new LookupForeignKey(){
            @Override
            public TableInfo getLookupTableInfo()
            {
                // TODO: mock?
                String name = queryName + "_tb" + eventTypeShort;
                UserSchema targetSchema = targetTable.getUserSchema().getDefaultSchema().getUserSchema(targetSchemaName);
                QueryDefinition qd = QueryService.get().createQueryDef(u, targetSchemaContainer, targetSchema, name);
                qd.setSql("SELECT t.*,\n" +
                        "CASE\n" +
                        "WHEN t.daysPost" + eventTypeShort + " IS NULL THEN NULL\n" +
                        "WHEN t.daysPost" + eventTypeShort + " <= 28 THEN (CAST(t.daysPost" + eventTypeShort + " AS VARCHAR) || ' DPI')\n" +
                        "ELSE (CAST(t.weeksPost" + eventTypeShort + " AS VARCHAR) || ' WPI')\n" +
                        "END as timePost" + eventTypeShort + "\n" +
                        "FROM (SELECT\n" +
                        "max(ad.date) as " + eventTypeShort.toLowerCase() + "Date,\n" +
                        // NOTE: CAST() is used to ensure whole numbers
                        "CONVERT(TIMESTAMPDIFF('SQL_TSI_DAY', CAST(max(ad.date) AS DATE), CAST(c." + dateColName + " AS DATE)), INTEGER) as daysPost" + eventTypeShort + ",\n" +
                        "CONVERT((CONVERT(TIMESTAMPDIFF('SQL_TSI_DAY', CAST(max(ad.date) AS DATE), CAST(c." + dateColName + " AS DATE)), INTEGER) / 7), INTEGER) as weeksPost" + eventTypeShort + ",\n" +
                        "ROUND(CONVERT(TIMESTAMPDIFF('SQL_TSI_DAY', CAST(max(ad.date) AS DATE), CAST(c." + dateColName + " AS DATE)), DOUBLE) / 7.0, 1) as weeksPost" + eventTypeShort + "Decimal,\n" +
                        "CONVERT(age_in_months(CAST(max(ad.date) AS DATE), CAST(c." + dateColName + " AS DATE)), DOUBLE) as monthsPost" + eventTypeShort + ",\n" +
                        "c." + pkCol.getFieldKey() + "\n" +
                        "FROM \"" + schemaName + "\".\"" + queryName + "\" c " +
                        "JOIN studies.subjectAnchorDates ad ON (ad.subjectId = c." + idCol.getFieldKey().toSQLString() + ")\n" +
                        "WHERE ad.eventLabel = '" + eventType + "'\n" +
                        "GROUP BY c.date, c." + pkCol.getFieldKey() + "\n" +
                        "HAVING count(DISTINCT c.date) = 1) t"
                );
                qd.setIsTemporary(true);

                List<QueryException> errors = new ArrayList<>();
                TableInfo ti = qd.getTable(errors, true);
                if (!errors.isEmpty())
                {
                    _log.warn("Error creating  lookup table for: " + schemaName + "." + queryName + " in container: " + targetSchema.getContainer().getPath());
                    for (QueryException e : errors)
                    {
                        _log.warn(e.getMessage(), e);
                    }
                }

                if (ti != null)
                {
                    ((BaseColumnInfo)ti.getColumn(pkCol.getName())).setHidden(true);
                    ((BaseColumnInfo)ti.getColumn(pkCol.getName())).setKeyField(true);

                    ((BaseColumnInfo)ti.getColumn(eventTypeShort.toLowerCase() + "Date")).setLabel(eventTypeShort + " Date");
                    ((BaseColumnInfo)ti.getColumn("daysPost" + eventTypeShort)).setLabel("Days Post-" + eventTypeShort);
                    ((BaseColumnInfo)ti.getColumn("weeksPost" + eventTypeShort)).setLabel("Weeks Post-" + eventTypeShort);
                    ((BaseColumnInfo)ti.getColumn("monthsPost" + eventTypeShort)).setLabel("Months Post-" + eventTypeShort);

                    BaseColumnInfo tpi = ((BaseColumnInfo)ti.getColumn("timePost" + eventTypeShort));
                    tpi.setLabel("Time Post-" + eventTypeShort);
                    tpi.setSortFieldKeys(Arrays.asList(FieldKey.fromString("daysPost" + eventTypeShort)));
                }

                return ti;
            }
        });

        targetTable.addColumn(col);
    }
}
