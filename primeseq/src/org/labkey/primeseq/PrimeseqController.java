/*
 * Copyright (c) 2019 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.labkey.primeseq;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.NotNull;
import org.json.JSONObject;
import org.labkey.api.action.ApiResponse;
import org.labkey.api.action.ApiSimpleResponse;
import org.labkey.api.action.ConfirmAction;
import org.labkey.api.action.MutatingApiAction;
import org.labkey.api.action.ReadOnlyApiAction;
import org.labkey.api.action.SpringActionController;
import org.labkey.api.audit.AuditLogService;
import org.labkey.api.audit.provider.SiteSettingsAuditProvider;
import org.labkey.api.cluster.ClusterService;
import org.labkey.api.data.Container;
import org.labkey.api.data.ContainerManager;
import org.labkey.api.data.ContainerType;
import org.labkey.api.data.DbScope;
import org.labkey.api.data.SQLFragment;
import org.labkey.api.data.SqlExecutor;
import org.labkey.api.discvrcore.annotation.UtilityAction;
import org.labkey.api.module.Module;
import org.labkey.api.module.ModuleLoader;
import org.labkey.api.pipeline.PipeRoot;
import org.labkey.api.pipeline.PipelineJob;
import org.labkey.api.pipeline.PipelineJobException;
import org.labkey.api.pipeline.PipelineService;
import org.labkey.api.pipeline.PipelineStatusFile;
import org.labkey.api.pipeline.PipelineUrls;
import org.labkey.api.security.RequiresPermission;
import org.labkey.api.security.RequiresSiteAdmin;
import org.labkey.api.security.permissions.ReadPermission;
import org.labkey.api.security.permissions.UpdatePermission;
import org.labkey.api.sequenceanalysis.pipeline.HasJobParams;
import org.labkey.api.sequenceanalysis.pipeline.JobResourceSettings;
import org.labkey.api.sequenceanalysis.pipeline.SequencePipelineService;
import org.labkey.api.sequenceanalysis.pipeline.ToolParameterDescriptor;
import org.labkey.api.util.HtmlString;
import org.labkey.api.util.PageFlowUtil;
import org.labkey.api.util.URLHelper;
import org.labkey.api.view.ActionURL;
import org.labkey.api.view.HtmlView;
import org.labkey.api.view.UnauthorizedException;
import org.labkey.api.writer.PrintWriters;
import org.labkey.primeseq.pipeline.MhcCleanupPipelineJob;
import org.springframework.validation.BindException;
import org.springframework.validation.Errors;
import org.springframework.web.servlet.ModelAndView;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class PrimeseqController extends SpringActionController
{
    private static final DefaultActionResolver _actionResolver = new DefaultActionResolver(PrimeseqController.class);
    public static final String NAME = "primeseq";
    private static final Logger _log = LogManager.getLogger(PrimeseqController.class);

    public PrimeseqController()
    {
        setActionResolver(_actionResolver);
    }

    @RequiresPermission(ReadPermission.class)
    public class GetNavItemsAction extends ReadOnlyApiAction<Object>
    {
        @Override
        public ApiResponse execute(Object form, BindException errors)
        {
            Map<String, Object> resultProperties = new HashMap<>();

            resultProperties.put("collaborations", getSection("/Labs/Bimber/Collaborations"));
            resultProperties.put("internal", getSection("/Internal"));
            resultProperties.put("labs", getSection("/Labs"));

            //for now, public is hard coded
            List<JSONObject> publicJson = new ArrayList<>();
            Container publicContainer = ContainerManager.getForPath("/Public");
            if (publicContainer != null)
            {
                JSONObject json = new JSONObject();
                json.put("name", "Front Page");
                json.put("path", ContainerManager.getHomeContainer().getPath());
                json.put("url", ContainerManager.getHomeContainer().getStartURL(getUser()).toString());
                json.put("canRead", ContainerManager.getHomeContainer().hasPermission(getUser(), ReadPermission.class));
                publicJson.add(json);

                json = new JSONObject();
                json.put("name", "Overview / Tutorials");
                json.put("path", publicContainer.getPath());
                json.put("url", publicContainer.getStartURL(getUser()).toString());
                json.put("canRead", publicContainer.hasPermission(getUser(), ReadPermission.class));
                publicJson.add(json);

                json = new JSONObject();
                Container publicBlast = ContainerManager.getForPath("/Public/PublicBLAST");
                if (publicBlast != null)
                {
                    json.put("name", "BLAST");
                    json.put("path", publicBlast.getPath());
                    json.put("url", new ActionURL("blast", "blast", publicBlast).toString());
                    json.put("canRead", publicBlast.hasPermission(getUser(), ReadPermission.class));
                    publicJson.add(json);
                }

                json = new JSONObject();
                json.put("name", "Genome Browser");
                json.put("path", publicContainer.getPath());
                json.put("url", new ActionURL("wiki", "page", publicContainer) + "name=Genome Browser Instructions");
                json.put("canRead", publicContainer.hasPermission(getUser(), ReadPermission.class));
                publicJson.add(json);

            }

            resultProperties.put("public", publicJson);
            resultProperties.put("success", true);

            return new ApiSimpleResponse(resultProperties);
        }

        private List<JSONObject> getSection(String path)
        {
            List<JSONObject> ret = new ArrayList<>();
            Container mainContainer = ContainerManager.getForPath(path);
            if (mainContainer != null)
            {
                for (Container c : mainContainer.getChildren())
                {
                    JSONObject json = new JSONObject();
                    json.put("name", c.getName());
                    json.put("title", c.getTitle());
                    json.put("path", c.getPath());
                    json.put("url", c.getStartURL(getUser()));
                    json.put("canRead", c.hasPermission(getUser(), ReadPermission.class));
                    ret.add(json);
                }
            }

            return ret;
        }
    }

    @RequiresSiteAdmin
    public static class EnsureModuleActiveAction extends ConfirmAction<Object>
    {
        @Override
        public ModelAndView getConfirmView(Object o, BindException errors) throws Exception
        {
            setTitle("Enable Module Across Site");

            return HtmlView.of("This will enable the PRIMe-seq module in any folder that has already enabled SequenceAnalysis.  Do you want to continue?");
        }

        @Override
        public boolean handlePost(Object o, BindException errors) throws Exception
        {
            Container root = ContainerManager.getRoot();
            processContainer(root);

            return true;
        }

        private void processContainer(Container c)
        {
            if (!c.isContainerFor(ContainerType.DataType.folderManagement))
            {
                return;
            }

            Set<Module> am = c.getActiveModules();
            Module primeSeq = ModuleLoader.getInstance().getModule(PrimeseqModule.NAME);
            if (am.contains(ModuleLoader.getInstance().getModule("SequenceAnalysis")) && !am.contains(primeSeq))
            {
                am = new HashSet<>(am);
                am.add(primeSeq);

                _log.info("Enabling Prime-seq module in container: " + c.getPath());
                c.setActiveModules(am, getUser());
            }

            for (Container child : c.getChildren())
            {
                processContainer(child);
            }
        }

        @Override
        public void validateCommand(Object o, Errors errors)
        {

        }

        @NotNull
        @Override
        public URLHelper getSuccessURL(Object o)
        {
            return PageFlowUtil.urlProvider(PipelineUrls.class).urlBegin(getContainer());
        }
    }

    @UtilityAction(label = "Update File Paths", description = "This action is designed to bulk update filepaths stored in the database, such as when a folder's file root is updated. This circumvents LabKey's normal file update listeners, and should only be performed if you are certain this is what you want. A reason for this is because the default codepath can be slow with extremely large moves.")
    @RequiresSiteAdmin
    public static class UpdateFilePathsAction extends ConfirmAction<UpdateFilePathsForm>
    {
        @Override
        public ModelAndView getConfirmView(UpdateFilePathsForm form, BindException errors)
        {
            StringBuilder html = new StringBuilder();
            if (form.getReplacementPrefix() == null)
            {
                html.append("This action is designed to bulk update filepaths stored in the database, such as when a folder's file root is updated. This circumvents LabKey's normal file update listeners, and should only be performed if you are certain this is what you want. A reason for this is because the default codepath can be slow with extremely large moves.");
                html.append("<br><br>");
                html.append("Enter the following:<br>");
                html.append("<table>");
                html.append("<tr><td><label for='sourcePrefix'>File Prefix to Replace:</label></td>");
                html.append("<td><input name='sourcePrefix' type='text' width='600' value='").append(HtmlString.of(form.getSourcePrefix())).append("'></td>");
                html.append("</tr>");
                html.append("<td><label for='replacementPrefix'>Replacement:</label></td>");
                html.append("<td><input name='replacementPrefix' type='text' width='600' value='" + HtmlString.of(form.getReplacementPrefix()) + "'></td>");
                html.append("</tr></table>");
                html.append("<br>");
                html.append("When you hit confirm, you will be given an intermediate page summarizing changes before any changes are actually committed. Note: this could potentially make changes site-wide. Continue?");

                return new HtmlView(HtmlString.unsafe(html.toString()));
            }
            else
            {
                return new HtmlView(HtmlString.unsafe(generateChangeSummary(form)));
            }
        }

        private String generateChangeSummary(UpdateFilePathsForm form)
        {

            String ret = "You entered the following values:" +
                    "<br>" +
                    "<table>" +
                    "<tr><td><label for='sourcePrefix'>File Prefix to Replace:</label></td>" +
                    "<td>" + HtmlString.of(form.getSourcePrefix()) + "</td>" +
                    "</tr>" +
                    "<tr><td><label for='replacementPrefix'>Replacement:</label></td>" +
                    "<td>" + HtmlString.of(form.getReplacementPrefix()) + "</td>" +
                    "</tr></table>" +
                    "<input type='hidden' name='updateDatabase' value='1'>" +
                    "The following SQL will be executed. Please check carefully before hitting confirm:" +
                    "<br>" +
                    "<pre>" +
                    HtmlString.of(getSql(form).toString()) +
                    "</pre>" +
                    "<br>" +
                    "Note: if the URL of the folder changed you may also want to execute something like the following (manually):<br>" +
                    "<pre>" +
                    HtmlString.of("UPDATE pipeline.StatusFiles SET DataUrl = replace(DataUrl, '<SOURCE_FOLDER_URL>', '<REPLACEMENT_FOLDER_URL>') ") +
                    HtmlString.of("WHERE DataUrl like '%<SOURCE_FOLDER_URL>%';") +
                    "</pre>" +
                    "<br>";

            return ret;
        }

        private String ensureSlashes(String input)
        {
            if (input == null)
            {
                return input;
            }

            if (!input.startsWith("/"))
            {
                input = "/" + input;
            }

            if (!input.endsWith("/"))
            {
                input = input + "/";
            }

            return input;
        }

        private SQLFragment getSql(UpdateFilePathsForm form)
        {
            // Ensure start/end with slash:
            String sourcePrefix = ensureSlashes(form.getSourcePrefix());
            String replacementPrefix = ensureSlashes(form.getReplacementPrefix());

            SQLFragment sql = new SQLFragment();

            sql.append("UPDATE Exp.Data SET DataFileUrl = replace(DataFileUrl, ").appendValue("file://" + sourcePrefix).append(", ").appendValue("file://" + replacementPrefix).append(") ");
            sql.append("WHERE DataFileUrl like ").appendValue("file://" + sourcePrefix + "%").append("\n");

            sql.append("UPDATE pipeline.StatusFiles SET FilePath = replace(FilePath, ").appendValue(sourcePrefix).append(", ").appendValue(replacementPrefix).append(") ");
            sql.append("WHERE FilePath like ").appendValue(sourcePrefix + "%");

            return sql;
        }
        @Override
        public boolean handlePost(UpdateFilePathsForm form, BindException errors) throws Exception
        {
            if (form.isUpdateDatabase())
            {
                SQLFragment sql = getSql(form);

                SqlExecutor se = new SqlExecutor(DbScope.getLabKeyScope());
                int rows = se.execute(sql);

                SiteSettingsAuditProvider.SiteSettingsAuditEvent event = new SiteSettingsAuditProvider.SiteSettingsAuditEvent(
                        ContainerManager.getRoot(),
                        "Updated site-wide file paths from " + form.getSourcePrefix() + " to " + form.getReplacementPrefix());
                event.setChanges(rows + " row(s) updated in database tables");
                AuditLogService.get().addEvent(getUser(), event);
            }

            return true;
        }

        @Override
        public void validateCommand(UpdateFilePathsForm form, Errors errors)
        {
            if (form.isUpdateDatabase() && form.getReplacementPrefix() == null)
            {
                errors.reject(ERROR_MSG, "Missing replacementPrefix");
            }

            if (form.isUpdateDatabase() && form.getSourcePrefix() == null)
            {
                errors.reject(ERROR_MSG, "Missing sourcePrefix");
            }
        }

        @Override
        public @NotNull URLHelper getSuccessURL(UpdateFilePathsForm form)
        {
            if (!form.isUpdateDatabase())
            {
                ActionURL url = new ActionURL(UpdateFilePathsAction.class, getContainer());
                url.addParameter("sourcePrefix", form.getSourcePrefix());
                url.addParameter("replacementPrefix", form.getReplacementPrefix());

                return url;
            }
            else
            {
                return getContainer().getStartURL(getUser());
            }
        }
    }

    public static class UpdateFilePathsForm
    {
        private String _sourcePrefix;
        private String _replacementPrefix;
        private boolean _updateDatabase = false;

        public String getSourcePrefix()
        {
            return _sourcePrefix;
        }

        public void setSourcePrefix(String sourcePrefix)
        {
            _sourcePrefix = sourcePrefix;
        }

        public String getReplacementPrefix()
        {
            return _replacementPrefix;
        }

        public void setReplacementPrefix(String replacementPrefix)
        {
            _replacementPrefix = replacementPrefix;
        }

        public boolean isUpdateDatabase()
        {
            return _updateDatabase;
        }

        public void setUpdateDatabase(boolean updateDatabase)
        {
            _updateDatabase = updateDatabase;
        }
    }

    @RequiresPermission(ReadPermission.class)
    public class GetResourceSettingsForJobAction extends ReadOnlyApiAction<GetResourceSettingsForJobForm>
    {
        @Override
        public ApiResponse execute(GetResourceSettingsForJobForm form, BindException errors)
        {
            if (form.getJobRowIds().isEmpty())
            {
                errors.reject(ERROR_MSG, "Must provide at least one JobId");
                return null;
            }

            List<JSONObject> resourceSettings = new ArrayList<>();
            for (JobResourceSettings settings : SequencePipelineService.get().getResourceSettings())
            {
                if (settings.isAvailable(getContainer()))
                {
                    for (ToolParameterDescriptor pd : settings.getParams())
                    {
                        resourceSettings.add(pd.toJSON());
                    }
                }
            }

            Map<String, Set<Object>> valueMap = new HashMap<>();
            for (Integer jobId : form.getJobRowIds())
            {
                PipelineStatusFile sf = PipelineService.get().getStatusFile(jobId);
                if (sf == null)
                {
                    errors.reject(ERROR_MSG, "Unknown job: " + jobId);
                    return null;
                }
                else if (!sf.lookupContainer().hasPermission(getUser(), ReadPermission.class))
                {
                    errors.reject(ERROR_MSG, "The current user does not have permission to view the folder: " + sf.lookupContainer().getPath());
                    return null;
                }

                File log = new File(sf.getFilePath());
                File json = ClusterService.get().getSerializedJobFile(log);
                if (!json.exists())
                {
                    errors.reject(ERROR_MSG, "Unable to find job JSON, expected: " + json.getPath());
                    return null;
                }

                try
                {
                    PipelineJob job = PipelineJob.readFromFile(json);
                    if (!(job instanceof HasJobParams sj))
                    {
                        errors.reject(ERROR_MSG, "Altering cluster params is only supported for sequence jobs");
                        return null;
                    }

                    JSONObject jobParams = sj.getParameterJson();
                    for (JSONObject jsonObj : resourceSettings)
                    {
                        String name = jsonObj.getString("name");
                        String jsonName = "resourceSettings.resourceSettings." + name;
                        if (jobParams.has(jsonName) && jobParams.get(jsonName) != null)
                        {
                            if (!valueMap.containsKey(name))
                            {
                                valueMap.put(name, new HashSet<>());
                            }

                            valueMap.get(name).add(jobParams.get(jsonName));
                        }
                    }
                }
                catch (IOException | PipelineJobException e)
                {
                    errors.reject(ERROR_MSG, "Unable to read pipeline JSON");
                    _log.error(e.getMessage(), e);
                    return null;
                }
            }

            Map<String, Object> ret = new HashMap<>();
            ret.put("name", "resourceSettings");
            for (JSONObject o : resourceSettings)
            {
                String name = o.getString("name");
                if (valueMap.containsKey(name) && valueMap.get(name).size() == 1)
                {
                    o.put("defaultValue", valueMap.get(name).iterator().next());
                    o.put("value", valueMap.get(name).iterator().next());
                }
            }

            ret.put("parameters", resourceSettings);

            return new ApiSimpleResponse(ret);
        }
    }

    @RequiresPermission(UpdatePermission.class)
    public class SetResourceSettingsForJobAction extends MutatingApiAction<GetResourceSettingsForJobForm>
    {
        @Override
        public void validateForm(GetResourceSettingsForJobForm form, Errors errors)
        {
            super.validateForm(form, errors);

            if (form.getJobRowIds().isEmpty())
            {
                errors.reject(ERROR_MSG, "Must provide JobId");
            }
        }

        @Override
        public Object execute(GetResourceSettingsForJobForm form, BindException errors) throws Exception
        {
            for (Integer jobId : form.getJobRowIds())
            {
                PipelineStatusFile sf = PipelineService.get().getStatusFile(jobId);
                if (sf == null)
                {
                    errors.reject(ERROR_MSG, "Unknown job: " + jobId);
                    return null;
                }
                else if (!sf.lookupContainer().hasPermission(getUser(), ReadPermission.class))
                {
                    errors.reject(ERROR_MSG, "The current user does not have permission to view the folder: " + sf.lookupContainer().getPath());
                    return null;
                }

                File log = new File(sf.getFilePath());
                File jobJson = ClusterService.get().getSerializedJobFile(log);
                if (!jobJson.exists())
                {
                    errors.reject(ERROR_MSG, "Unable to find job JSON, expected: " + jobJson.getPath());
                    return null;
                }

                PipelineJob job = null;
                try
                {
                    job = PipelineJob.readFromFile(jobJson);
                    if (!(job instanceof HasJobParams sj))
                    {
                        errors.reject(ERROR_MSG, "Changing cluster parameters is only supported for Sequence jobs");
                        return null;
                    }

                    if (!job.getContainer().hasPermission(getUser(), UpdatePermission.class))
                    {
                        throw new UnauthorizedException("Insufficient permissions to edit job");
                    }

                    JSONObject json = sj.getParameterJson();

                    JSONObject paramJson = new JSONObject(form.getParamJson());
                    for (String prop : paramJson.keySet())
                    {
                        json.put(prop, paramJson.get(prop));
                    }

                    try (PrintWriter writer = PrintWriters.getPrintWriter(sj.getParametersFile().openOutputStream()))
                    {
                        writer.write(json.toString(1));
                    }

                    File submitScript = ClusterService.get().getExpectedSubmitScript(job);
                    if (submitScript == null)
                    {
                        _log.error("Unable to find submit script for job: " + sf.getRowId());
                    }
                    else if (submitScript.exists())
                    {
                        submitScript.delete();
                    }
                }
                catch (Exception e)
                {
                    if (job != null)
                    {
                        job.getLogger().error("Unable to update job params", e);
                    }
                    else
                    {
                        _log.error("Unable to update job params", e);
                    }
                }
            }

            return null;
        }
    }

    public static class GetResourceSettingsForJobForm
    {
        private String _jobIds;
        private String _paramJson;

        public String getJobIds()
        {
            return _jobIds;
        }

        public void setJobIds(String jobIds)
        {
            _jobIds = jobIds;
        }

        public String getParamJson()
        {
            return _paramJson;
        }

        public void setParamJson(String paramJson)
        {
            _paramJson = paramJson;
        }

        public Collection<Integer> getJobRowIds()
        {
            Set<Integer> ret = new HashSet<>();
            for (String id : getJobIds().split(","))
            {
                ret.add(Integer.parseInt(StringUtils.trimToNull(id)));
            }

            return ret;
        }
    }

    @UtilityAction(label = "Perform MHC Cleanup", description = "This will run a pipeline job to delete low-frequency MHC results to save space")
    @RequiresPermission(UpdatePermission.class)
    public static class PerformMhcCleanupAction extends ConfirmAction<PerformMhcCleanupForm>
    {
        @Override
        public ModelAndView getConfirmView(PerformMhcCleanupForm o, BindException errors)
        {
            setTitle("Run MHC Maintenance");

            return new HtmlView(HtmlString.unsafe(HtmlString.of("This will run a pipeline job to delete low-frequency MHC results to save space. Do you want to continue?") +
                    "<br>Check box to delete records: <input type=\"checkbox\" name=\"performDeletes\" />" +
                    "<br>Delete multi-lineage records: <input type=\"checkbox\" name=\"deleteMultiLineage\" />" +
                    "<br>Min Analysis ID: <input type=\"input\" name=\"minAnalysisId\" value=\"1\" />"
            ));
        }

        @Override
        public boolean handlePost(PerformMhcCleanupForm o, BindException errors) throws Exception
        {
            PipeRoot pipelineRoot = PipelineService.get().findPipelineRoot(getContainer());
            MhcCleanupPipelineJob job = new MhcCleanupPipelineJob(getContainer(), getUser(), getViewContext().getActionURL(), pipelineRoot, o.isPerformDeletes(), o.getMinAnalysisId());
            if (o.isDeleteMultiLineage()) {
                job.setDropMultiLineageMHC(o.isDeleteMultiLineage());
            }

            PipelineService.get().queueJob(job);

            return true;
        }

        @Override
        public void validateCommand(PerformMhcCleanupForm o, Errors errors)
        {

        }

        @Override
        public @NotNull URLHelper getSuccessURL(PerformMhcCleanupForm o)
        {
            return PageFlowUtil.urlProvider(PipelineUrls.class).urlBegin(getContainer());
        }
    }

    public static class PerformMhcCleanupForm
    {
        private boolean _performDeletes = false;
        private boolean _deleteMultiLineage = false;
        private int _minAnalysisId = 0;

        public boolean isPerformDeletes()
        {
            return _performDeletes;
        }

        public void setPerformDeletes(boolean performDeletes)
        {
            _performDeletes = performDeletes;
        }

        public int getMinAnalysisId()
        {
            return _minAnalysisId;
        }

        public void setMinAnalysisId(int minAnalysisId)
        {
            _minAnalysisId = minAnalysisId;
        }

        public boolean isDeleteMultiLineage()
        {
            return _deleteMultiLineage;
        }

        public void setDeleteMultiLineage(boolean deleteMultiLineage)
        {
            _deleteMultiLineage = deleteMultiLineage;
        }
    }

    @RequiresPermission(UpdatePermission.class)
    public static class DeleteJobCheckpointAction extends MutatingApiAction<DeleteJobCheckpointForm>
    {
        @Override
        public Object execute(DeleteJobCheckpointForm form, BindException errors) throws Exception
        {
            String jobIDs = StringUtils.trimToNull(form.getJobIds());
            if (jobIDs == null)
            {
                errors.reject(ERROR_MSG, "No JobIds provided");
                return false;
            }

            int jobsUpdated = 0;
            int jobsRestarted = 0;

            Set<String> jobs = new HashSet<>(Arrays.asList(jobIDs.split(",")));
            for (String id : jobs)
            {
                int jobId = Integer.parseInt(StringUtils.trimToNull(id));
                PipelineStatusFile sf = PipelineService.get().getStatusFile(jobId);
                if (sf == null)
                {
                    errors.reject(ERROR_MSG, "Unable to find job: " + id);
                    return false;
                }

                if (!sf.lookupContainer().hasPermission(getUser(), UpdatePermission.class))
                {
                    errors.reject(ERROR_MSG, "Insufficient permissions to update job: " + id);
                    return false;
                }

                if (sf.getFilePath() == null)
                {
                    errors.reject(ERROR_MSG, "Unable to find log file: " + sf.getJobId());
                    return false;
                }

                File dir = new File(sf.getFilePath()).getParentFile();
                if (!dir.exists())
                {
                    errors.reject(ERROR_MSG, "Unable to find job directory: " + sf.getJobId());
                    return false;
                }

                for (String fn : Arrays.asList("processVariantsCheckpoint.json", "alignmentCheckpoint.json", "processSingleCellCheckpoint.json"))
                {
                    File checkpoint = new File(dir, fn);
                    if (checkpoint.exists())
                    {
                        jobsUpdated++;
                        checkpoint.delete();

                        break;
                    }
                }

                if (form.isRestartJobs())
                {
                    if (PipelineJob.TaskStatus.error.name().equalsIgnoreCase(sf.getStatus()) || PipelineJob.TaskStatus.cancelled.name().equalsIgnoreCase(sf.getStatus()))
                    {
                        jobsRestarted++;
                        PipelineJob job = sf.createJobInstance();
                        PipelineService.get().queueJob(job);
                    }
                }
            }

            return new ApiSimpleResponse(Map.of("success", true, "jobsUpdated", jobsUpdated, "jobsRestarted", jobsRestarted));
        }
    }

    public static class DeleteJobCheckpointForm
    {
        private String _jobIds;

        private boolean _restartJobs = false;

        public String getJobIds()
        {
            return _jobIds;
        }

        public void setJobIds(String jobIds)
        {
            _jobIds = jobIds;
        }

        public boolean isRestartJobs()
        {
            return _restartJobs;
        }

        public void setRestartJobs(boolean restartJobs)
        {
            _restartJobs = restartJobs;
        }
    }
}