package org.labkey.sivstudies.query;

import org.labkey.api.basestudy.query.AbstractStudiesCustomizer;
import org.labkey.api.basestudy.query.AutoCreateDemographicsTrigger;
import org.labkey.api.data.AbstractTableInfo;
import org.labkey.api.data.BaseColumnInfo;
import org.labkey.api.data.ColumnInfo;
import org.labkey.api.data.Container;
import org.labkey.api.data.JdbcType;
import org.labkey.api.data.SQLFragment;
import org.labkey.api.data.TableInfo;
import org.labkey.api.data.WrappedColumn;
import org.labkey.api.query.ExprColumn;
import org.labkey.api.query.FieldKey;
import org.labkey.api.query.LookupForeignKey;
import org.labkey.api.query.QueryDefinition;
import org.labkey.api.query.QueryException;
import org.labkey.api.query.QueryService;
import org.labkey.api.query.UserSchema;
import org.labkey.api.security.User;
import org.labkey.api.studies.StudiesService;
import org.labkey.api.studies.query.ResultsOORDisplayColumn;
import org.labkey.api.study.Dataset;
import org.labkey.api.study.DatasetTable;

import java.util.ArrayList;
import java.util.List;

public class SivStudiesCustomizer extends AbstractStudiesCustomizer
{
    @Override
    public void customize(TableInfo tableInfo)
    {
        StudiesService.get().getStudiesTableCustomizer().customize(tableInfo);
        if (tableInfo instanceof DatasetTable ds)
        {
            performDatasetCustomization(ds);
        }
        else if ("chemistryPivot".equalsIgnoreCase(tableInfo.getName()) | "hematologyPivot".equalsIgnoreCase(tableInfo.getName()))
        {
            if (tableInfo instanceof AbstractTableInfo ati)
            {
                appendDemographicsColumns(ati);
            }
        }
    }

    public void performDatasetCustomization(DatasetTable ds)
    {
        if (ds instanceof AbstractTableInfo ati)
        {
            _log.debug("Customizing dataset: {}", ds.getName());

            if (!ds.getDataset().isDemographicData())
            {
                appendAgeAtTimeCol(ds.getUserSchema(), ati, ID_COL, DATE_COL);
                appendPvlColumns(ds, ID_COL, DATE_COL);
                appendSivChallengeColumns(ati, ID_COL, DATE_COL);
                appendArtColumns(ds, ID_COL, DATE_COL);
            }

            appendDemographicsColumns(ati);

            addNumericValuesTrigger(ati);
            if ("viralLoads".equalsIgnoreCase(ds.getName()))
            {
                customizeViralLoads(ati);
            }

            if ("assignment".equalsIgnoreCase(ds.getName()))
            {
                ati.addTriggerFactory(StudiesService.get().getStudiesTriggerFactory());
                ati.addTriggerFactory(new AutoCreateDemographicsTrigger.Factory());
            }
        }
        else
        {
            _log.error("Expected DatasetTable to be instanceof AbstractTableInfo: " + ds.getName());
        }
    }

    private void appendDemographicsColumns(AbstractTableInfo parentTable)
    {
        if (parentTable.getColumn("mhcGenotypes") == null)
        {
            BaseColumnInfo colInfo = getWrappedIdCol(parentTable.getUserSchema(), "demographicsMHC", parentTable, "mhcGenotypes");
            colInfo.setLabel("MHC Genotypes");
            parentTable.addColumn(colInfo);
        }

        if (parentTable.getColumn("projects") == null)
        {
            BaseColumnInfo colInfo = getWrappedIdCol(parentTable.getUserSchema(), "demographicsProjects", parentTable, "projects");
            colInfo.setLabel("Project Summary");
            parentTable.addColumn(colInfo);
        }

        if (parentTable.getColumn("immunizations") == null)
        {
            BaseColumnInfo colInfo = getWrappedIdCol(parentTable.getUserSchema(), "demographicsImmunizations", parentTable, "immunizations");
            colInfo.setLabel("Immunization Summary");
            parentTable.addColumn(colInfo);
        }

        if (parentTable.getColumn("interventions") == null)
        {
            BaseColumnInfo colInfo = getWrappedIdCol(parentTable.getUserSchema(), "demographicsInterventions", parentTable, "interventions");
            colInfo.setLabel("Interventions");
            parentTable.addColumn(colInfo);
        }

        if (parentTable.getColumn("outcomes") == null)
        {
            BaseColumnInfo colInfo = getWrappedIdCol(parentTable.getUserSchema(), "demographicsOutcomes", parentTable, "outcomes");
            colInfo.setLabel("Outcomes");
            parentTable.addColumn(colInfo);
        }

        if (parentTable.getColumn("sivART") == null)
        {
            BaseColumnInfo colInfo = getWrappedIdCol(parentTable.getUserSchema(), "demographicsChallengeAndArt", parentTable, "sivART");
            colInfo.setLabel("SIV/ART Dates");
            parentTable.addColumn(colInfo);
        }

        if (parentTable.getColumn("pvlInfo") == null)
        {
            BaseColumnInfo colInfo = getWrappedIdCol(parentTable.getUserSchema(), "demographicsPVL", parentTable, "pvlInfo");
            colInfo.setLabel("PVL Info");
            parentTable.addColumn(colInfo);
        }
    }

    private void appendPvlColumns(DatasetTable ds, String subjectColName, String dateColName)
    {
        final String name = "viralLoad";
        if (ds.getColumn(name) != null)
        {
            return;
        }

        Dataset vl = ds.getDataset().getStudy().getDatasetByName("viralloads");
        if (vl == null)
        {
            return;
        }

        if (ds instanceof AbstractTableInfo ti)
        {
            ColumnInfo subjectCol = ti.getColumn(subjectColName);
            ColumnInfo dateCol = ti.getColumn(dateColName);

            final String tableName = vl.getDomain().getStorageTableName();
            SQLFragment sql = new SQLFragment("(SELECT CASE WHEN count(t.result) = 1 THEN max(t.result) ELSE null END as expr FROM studydataset." + tableName + " t WHERE t.participantid = " + ExprColumn.STR_TABLE_ALIAS + ".participantid AND CAST(t.date AS DATE) = CAST(" + ExprColumn.STR_TABLE_ALIAS + ".date AS DATE) AND t.sampletype = 'Plasma' AND t.target = 'SIV')");
            ExprColumn newCol = new ExprColumn(ti, name, sql, JdbcType.DOUBLE, subjectCol, dateCol);
            newCol.setDescription("Displays the viral load from this timepoint, if present");
            newCol.setLabel("SIV PVL (copies/mL)");
            newCol.setDisplayColumnFactory(ResultsOORDisplayColumn::new);
            ti.addColumn(newCol);

            String nameOOR = name + "OORIndicator";
            SQLFragment sqlOOR = new SQLFragment("(SELECT CASE WHEN count(t.result) = 1 THEN max(t.resultOORIndicator) ELSE null END as expr FROM studydataset." + tableName + " t WHERE t.participantid = " + ExprColumn.STR_TABLE_ALIAS + ".participantid AND CAST(t.date AS DATE) = CAST(" + ExprColumn.STR_TABLE_ALIAS + ".date AS DATE) AND t.sampletype = 'Plasma' AND t.target = 'SIV')");
            ExprColumn newColOOR = new ExprColumn(ti, nameOOR, sqlOOR, JdbcType.VARCHAR, subjectCol, dateCol);
            newColOOR.setDescription("For the corresponding PVL, this indicates if the value is out-of-range");
            newColOOR.setLabel("SIV PVL OOR Indicator");
            newColOOR.setHidden(true);

            ti.addColumn(newColOOR);

            String nameHasPvl = name + "HasPvl";
            SQLFragment sqlHasPvl = new SQLFragment("(SELECT CASE WHEN count(*) > 0 THEN " + ti.getSqlDialect().getBooleanTRUE() + " ELSE " + ti.getSqlDialect().getBooleanFALSE() + " END as expr FROM studydataset." + tableName + " t WHERE t.participantid = " + ExprColumn.STR_TABLE_ALIAS + ".participantid AND t.sampletype = 'Plasma' AND t.target = 'SIV')");
            ExprColumn newColHasPvl = new ExprColumn(ti, nameHasPvl, sqlHasPvl, JdbcType.DOUBLE, subjectCol, dateCol);
            newColHasPvl.setDescription("Displays whether this animal has any positive SIV PVLs");
            newColHasPvl.setLabel("Has Positive SIV PVL?");
            ti.addColumn(newColHasPvl);
        }
    }

    private void appendSivChallengeColumns(AbstractTableInfo targetTable, String subjectColName, String dateColName)
    {
        appendChallengeColumns(targetTable, subjectColName, dateColName, "timePostSivChallenge", "SIV Infection", "SIV Infection", "Infection");
    }

    private void appendArtColumns(DatasetTable ds, String subjectColName, String dateColName)
    {
        String name = "artInformation";
        if (ds.getColumn(name) != null)
            return;

        final ColumnInfo pkCol = getPkCol(ds);
        if (pkCol == null)
            return;

        final ColumnInfo idCol = ds.getColumn(subjectColName);
        if (idCol == null)
            return;

        final ColumnInfo dateCol = ds.getColumn(dateColName);
        if (dateCol == null)
            return;

        Dataset treatments = ds.getDataset().getStudy().getDatasetByName("treatments");
        if (treatments == null)
        {
            return;
        }

        final String targetSchemaName = ds.getUserSchema().getName();
        final Container targetSchemaContainer = ds.getUserSchema().getContainer();
        final User u = ds.getUserSchema().getUser();
        final String schemaName = ds.getPublicSchemaName();
        final String queryName = ds.getName();

        WrappedColumn col = new WrappedColumn(pkCol, name);
        col.setLabel("ART Information");
        col.setReadOnly(true);
        col.setIsUnselectable(true);
        col.setUserEditable(false);
        col.setFk(new LookupForeignKey(){
            @Override
            public TableInfo getLookupTableInfo()
            {
                String name = queryName + "_artData";
                UserSchema targetSchema = ds.getUserSchema().getDefaultSchema().getUserSchema(targetSchemaName);
                QueryDefinition qd = QueryService.get().createQueryDef(u, targetSchemaContainer, targetSchema, name);
                qd.setSql("SELECT\n" +
                        "min(tr.date) as artInitiation,\n" +
                        "CONVERT(TIMESTAMPDIFF('SQL_TSI_DAY', CAST(min(tr.date) AS DATE), CAST(c." + dateColName + " AS DATE)), INTEGER) as daysPostArtInitiation,\n" +
                        "CONVERT(TIMESTAMPDIFF('SQL_TSI_DAY', CAST(min(tr.date) AS DATE), CAST(c." + dateColName + " AS DATE)) / 7, INTEGER) as weeksPostArtInitiation,\n" +
                        "CONVERT(age_in_months(CAST(min(tr.date) AS DATE), CAST(c." + dateColName + " AS DATE)), FLOAT) as monthsPostArtInitiation,\n" +
                        "max(tr.enddate) as artRelease,\n" +
                        "CONVERT(CASE WHEN max(tr.enddate) IS NULL THEN NULL ELSE TIMESTAMPDIFF('SQL_TSI_DAY', CAST(max(tr.enddate) AS DATE), CAST(c." + dateColName + " AS DATE)) END, INTEGER) as daysPostArtRelease,\n" +
                        "CONVERT(CASE WHEN max(tr.enddate) IS NULL THEN NULL ELSE TIMESTAMPDIFF('SQL_TSI_DAY', CAST(max(tr.enddate) AS DATE), CAST(c." + dateColName + " AS DATE)) END  / 7, INTEGER) as weeksPostArtRelease,\n" +
                        "CONVERT(CASE WHEN max(tr.enddate) IS NULL THEN NULL ELSE age_in_months(CAST(max(tr.enddate) AS DATE), CAST(c." + dateColName + " AS DATE)) END, FLOAT) as monthsPostArtRelease,\n" +
                        "CAST(CASE WHEN CAST(min(tr.date) AS DATE) <= CAST(c." + dateCol.getFieldKey().toString()  + " AS DATE) AND CAST(max(coalesce(tr.enddate, now())) AS DATE) >= CAST(c." + dateCol.getFieldKey().toString() + " AS DATE) THEN 'Y' ELSE null END as VARCHAR) as onArt,\n" +
                        "GROUP_CONCAT(DISTINCT tr.treatment) AS artTreatment,\n" +
                        "c." + pkCol.getFieldKey().toString() + "\n" +
                        "FROM \"" + schemaName + "\".\"" + queryName + "\" c " +
                        // TODO: consider whether this should include all dates
                        "JOIN study.treatments tr ON (tr.category = 'ART' AND CAST(tr.date AS DATE) <= CAST(c." + dateCol.getFieldKey().toString() + " AS DATE) AND tr.Id = c." + idCol.getFieldKey().toSQLString() + ")\n" +
                        "GROUP BY c." + dateCol.getFieldKey().toString()  + ", c." + pkCol.getFieldKey().toString() + "\n" +
                        "HAVING COUNT(DISTINCT tr.date) = 1"
                );
                qd.setIsTemporary(true);

                List<QueryException> errors = new ArrayList<>();
                TableInfo ti = qd.getTable(errors, true);
                if (!errors.isEmpty())
                {
                    _log.warn("Error creating artData lookup table for: " + schemaName + "." + queryName + " in container: " + targetSchema.getContainer().getPath());
                    for (QueryException e : errors)
                    {
                        _log.warn(e.getMessage(), e);
                    }
                }

                if (ti != null)
                {
                    ((BaseColumnInfo)ti.getColumn(pkCol.getName())).setHidden(true);
                    ((BaseColumnInfo)ti.getColumn(pkCol.getName())).setKeyField(true);

                    ((BaseColumnInfo)ti.getColumn("artInitiation")).setLabel("ART Initiation");
                    ((BaseColumnInfo)ti.getColumn("artRelease")).setLabel("ART Release");

                    ((BaseColumnInfo)ti.getColumn("daysPostArtInitiation")).setLabel("Days Post-ART Initiation");
                    ((BaseColumnInfo)ti.getColumn("weeksPostArtInitiation")).setLabel("Weeks Post-ART Initiation");
                    ((BaseColumnInfo)ti.getColumn("monthsPostArtInitiation")).setLabel("Months Post-ART Initiation");

                    ((BaseColumnInfo)ti.getColumn("daysPostArtRelease")).setLabel("Days Post-ART Release");
                    ((BaseColumnInfo)ti.getColumn("weeksPostArtRelease")).setLabel("Weeks Post-ART Release");
                    ((BaseColumnInfo)ti.getColumn("monthsPostArtRelease")).setLabel("Months Post-ART Release");

                    ((BaseColumnInfo)ti.getColumn("artTreatment")).setLabel("ART Treatment(s)");
                    ((BaseColumnInfo)ti.getColumn("onArt")).setLabel("Overlaps ART?");
                }

                return ti;
            }
        });

        if (ds instanceof AbstractTableInfo ati)
        {
            ati.addColumn(col);
        }
    }

    // TODO: was on ART or not??

    private void customizeViralLoads(AbstractTableInfo ati)
    {
        ati.addTriggerFactory(new ViralLoadsTriggerFactory());
    }
}
