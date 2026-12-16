package org.labkey.tbstudies.query;

import org.labkey.api.basestudy.query.AbstractStudiesCustomizer;
import org.labkey.api.data.AbstractTableInfo;
import org.labkey.api.data.BaseColumnInfo;
import org.labkey.api.data.TableInfo;
import org.labkey.api.studies.StudiesService;
import org.labkey.api.study.DatasetTable;

public class NhpTbStudiesCustomizer extends AbstractStudiesCustomizer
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
                appendTbChallengeColumns(ati, ID_COL, DATE_COL);
            }

            appendDemographicsColumns(ati);

            addNumericValuesTrigger(ati);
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
    }

    private void appendTbChallengeColumns(AbstractTableInfo targetTable, String subjectColName, String dateColName)
    {
        appendChallengeColumns(targetTable, subjectColName, dateColName, "timePostTbChallenge", "Mtb Challenge", "Mtb Challenge", "Challenge");
        appendChallengeColumns(targetTable, subjectColName, dateColName, "timePostVaccination", "Vaccination", "Vaccination Start", "Vaccination");
    }
}
