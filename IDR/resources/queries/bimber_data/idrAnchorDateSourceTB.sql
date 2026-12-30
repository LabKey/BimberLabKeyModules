SELECT

Rh as subjectId,
PID0 as date,
'Mtb Challenge' as eventLabel,
'Hansen/IDR' as dataSource

FROM bimber_data.subjects
WHERE PID0 IS NOT NULL
AND Cohort IN ('PC529', 'PC549', 'PC585', 'PC609')

UNION ALL

SELECT

Rh as subjectId,
D0 as date,
'Vaccination Start' as eventLabel,
'Hansen/IDR' as dataSource

FROM bimber_data.subjects
WHERE D0 IS NOT NULL
  AND Cohort IN ('PC529', 'PC549', 'PC585', 'PC609')