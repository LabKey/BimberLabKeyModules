SELECT

    s1.subjectId as Id,
    s1.date,
    s1.tissue,

    ('Assay(s): ' || assayType || char(10) ||
        'Stims(s): ' || stims || char(10)) as description,
    'Bimber Lab' as dataSource,
    'scRNA-seq' as category,
    s1.accessions

FROM (SELECT
          s.sortid.sampleid.subjectId,
          s.sortid.sampleid.sampleDate as date,
    GROUP_CONCAT(DISTINCT s.sortid.sampleid.tissue, ', ') as tissue,
    GROUP_CONCAT(DISTINCT s.sortid.sampleid.assayType, ', ') as assayType,
    GROUP_CONCAT(DISTINCT s.sortid.sampleid.stim, ', ') as stims,
    GROUP_CONCAT(DISTINCT s.readsetId.sraruns, ', ') as accessions,

      FROM "/Labs/Bimber".singlecell.cDNA_libraries s
      GROUP BY s.sortid.sampleid.subjectId, s.sortid.sampleid.sampleDate, s.sortid.sampleid.tissue
     ) s1

UNION ALL

SELECT

    s1.subjectId as Id,
    s1.date,
    s1.sampletype as tissue,

    ('Assay(s): ' || application || char(10) ||
        'Types(s): ' || coalesce(librarytype, 'N/A') || char(10) ||
        'Sample Types(s): ' || coalesce(sampletype, 'N/A')
        ) as description,
    'Bimber Lab' as dataSource,
    'RNA-seq' as category,
    s1.accessions

FROM (SELECT
      s.subjectId,
      s.sampleDate as date,
      s.application,
      s.sampletype,
      s.libraryType,
      group_concat(DISTINCT s.sraRuns) as accessions

      FROM "/Labs/Bimber".sequenceanalysis.sequence_readsets s
      WHERE s.subjectId IS NOT NULL AND s.application = 'RNA-seq' AND s.sampleDate IS NOT NULL
        AND is_distinct_from(librarytype, 'SMART-seq2')
      GROUP BY s.subjectId, s.sampleDate, s.sampletype, s.application, s.libraryType
     ) s1