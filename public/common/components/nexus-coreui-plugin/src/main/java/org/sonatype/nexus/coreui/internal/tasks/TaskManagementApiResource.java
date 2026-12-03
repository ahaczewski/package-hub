/*
 * Sonatype Nexus (TM) Open Source Version
 * Copyright (c) 2008-present Sonatype, Inc.
 * All rights reserved. Includes the third-party code listed at http://links.sonatype.com/products/nexus/oss/attributions.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse Public License Version 1.0,
 * which accompanies this distribution and is available at http://www.eclipse.org/legal/epl-v10.html.
 *
 * Sonatype Nexus (TM) Professional Version is available from Sonatype, Inc. "Sonatype" and "Sonatype Nexus" are trademarks
 * of Sonatype, Inc. Apache Maven is a trademark of the Apache Software Foundation. M2eclipse is a trademark of the
 * Eclipse Foundation. All other trademarks are the property of their respective owners.
 */
package org.sonatype.nexus.coreui.internal.tasks;

import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.sonatype.nexus.api.extdirect.common.FormFieldXO;
import org.sonatype.nexus.api.extdirect.common.tasks.TaskComponentSupport;
import org.sonatype.nexus.api.extdirect.common.tasks.TaskTypeXO;
import org.sonatype.nexus.rest.Resource;
import org.sonatype.nexus.rest.WebApplicationMessageException;
import org.sonatype.nexus.scheduling.TaskInfo;
import org.sonatype.nexus.scheduling.TaskNotificationCondition;
import org.sonatype.nexus.scheduling.TaskScheduler;
import org.sonatype.nexus.scheduling.api.TaskXO;

import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Response.Status;
import org.apache.shiro.authz.annotation.RequiresAuthentication;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static com.google.common.base.Strings.isNullOrEmpty;
import static jakarta.ws.rs.core.MediaType.APPLICATION_JSON;
import static jakarta.ws.rs.core.Response.Status.BAD_REQUEST;
import static jakarta.ws.rs.core.Response.Status.NOT_FOUND;
import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.rest.APIConstants.V1_API_PREFIX;

/**
 * Creates, changes and deletes scheduled tasks. An update keeps the properties it does not mention.
 */
@Component
@Path(TaskManagementApiResource.RESOURCE_URI)
@Consumes(APPLICATION_JSON)
@Produces(APPLICATION_JSON)
public class TaskManagementApiResource
    implements Resource
{
  static final String RESOURCE_URI = V1_API_PREFIX + "/tasks";

  private final TaskComponentSupport tasks;

  private final TaskScheduler taskScheduler;

  @Autowired
  public TaskManagementApiResource(final TaskComponentSupport tasks, final TaskScheduler taskScheduler) {
    this.tasks = requireNonNull(tasks);
    this.taskScheduler = requireNonNull(taskScheduler);
  }

  public record TemplateXO(
      String type,
      String name,
      boolean enabled,
      Map<String, String> properties,
      List<FormFieldXO> formFields,
      Boolean concurrentRun)
  {
    static TemplateXO from(final TaskTypeXO type) {
      List<FormFieldXO> formFields = type.getFormFields() == null ? List.of() : type.getFormFields();
      Map<String, String> properties = new HashMap<>();
      formFields.forEach(field -> properties.put(field.getId(), field.getInitialValue()));
      return new TemplateXO(type.getId(), type.getName(), true, properties, formFields, type.getConcurrentRun());
    }
  }

  /**
   * @param schedule manual, once, hourly, daily, weekly, monthly or cron
   * @param startDate in milliseconds; required by every schedule except manual and cron
   * @param timeZoneOffset such as +01:00; the server's when missing
   * @param recurringDays weekly: 1 (Sunday) to 7; monthly: 1 to 31, or 999 for the last day
   */
  public record FrequencyXO(
      String schedule,
      Long startDate,
      String timeZoneOffset,
      Integer[] recurringDays,
      String cronExpression)
  {
  }

  public record TaskRequestXO(
      String type,
      String name,
      Boolean enabled,
      String alertEmail,
      TaskNotificationCondition notificationCondition,
      FrequencyXO frequency,
      Map<String, String> properties)
  {
  }

  @GET
  @Path("/templates")
  @RequiresAuthentication
  @RequiresPermissions("nexus:tasks:read")
  public List<TemplateXO> templates() {
    return tasks.readTypes().stream().filter(TaskTypeXO::getExposed).map(TemplateXO::from).toList();
  }

  @POST
  @RequiresAuthentication
  @RequiresPermissions("nexus:tasks:create")
  public TaskXO create(@NotNull final TaskRequestXO request) throws Exception {
    boolean known = taskScheduler.getTaskFactory()
        .getDescriptors()
        .stream()
        .anyMatch(descriptor -> descriptor.isExposed() && descriptor.getId().equals(request.type()));
    if (!known) {
      throw error(BAD_REQUEST, "Unknown task type: " + request.type());
    }
    TaskInfo task = find(tasks.create(toTask(null, request)).getId());
    return TaskXO.fromTaskInfo(task, taskScheduler.toExternalTaskState(task));
  }

  @PUT
  @Path("/{id}")
  @RequiresAuthentication
  @RequiresPermissions("nexus:tasks:update")
  public void update(@PathParam("id") final String id, @NotNull final TaskRequestXO request) throws Exception {
    find(id);
    tasks.update(toTask(id, request));
  }

  @DELETE
  @Path("/{id}")
  @RequiresAuthentication
  @RequiresPermissions("nexus:tasks:delete")
  public void delete(@PathParam("id") final String id) {
    find(id);
    tasks.remove(id);
  }

  private TaskInfo find(final String id) {
    return Optional.ofNullable(taskScheduler.getTaskById(id))
        .filter(task -> task.getConfiguration().isVisible())
        .orElseThrow(() -> error(NOT_FOUND, "Task not found: " + id));
  }

  private org.sonatype.nexus.api.extdirect.common.tasks.TaskXO toTask(
      final String id,
      final TaskRequestXO request)
  {
    FrequencyXO frequency = validate(request.frequency());
    org.sonatype.nexus.api.extdirect.common.tasks.TaskXO task =
        new org.sonatype.nexus.api.extdirect.common.tasks.TaskXO();
    task.setId(id);
    task.setTypeId(request.type());
    task.setName(request.name());
    task.setEnabled(request.enabled());
    task.setAlertEmail(request.alertEmail());
    task.setNotificationCondition(request.notificationCondition() == null
        ? TaskNotificationCondition.FAILURE
        : request.notificationCondition());
    task.setProperties(request.properties() == null ? Map.of() : request.properties());
    task.setSchedule("cron".equals(frequency.schedule()) ? "advanced" : frequency.schedule());
    task.setStartDate(frequency.startDate() == null ? null : new Date(frequency.startDate()));
    task.setTimeZoneOffset(isNullOrEmpty(frequency.timeZoneOffset())
        ? OffsetDateTime.now().getOffset().getId()
        : frequency.timeZoneOffset());
    task.setRecurringDays(frequency.recurringDays());
    task.setCronExpression(frequency.cronExpression());
    return task;
  }

  private FrequencyXO validate(final FrequencyXO frequency) {
    String schedule = frequency == null || frequency.schedule() == null ? "" : frequency.schedule();
    switch (schedule) {
      case "manual":
        break;
      case "cron":
        require(!isNullOrEmpty(frequency.cronExpression()), "A cron schedule needs a cronExpression");
        try {
          taskScheduler.getScheduleFactory().cron(new Date(), frequency.cronExpression());
        }
        catch (IllegalArgumentException e) {
          throw error(BAD_REQUEST, e.getMessage());
        }
        break;
      case "weekly", "monthly":
        require(frequency.recurringDays() != null && frequency.recurringDays().length > 0,
            "A " + schedule + " schedule needs recurringDays");
        require(frequency.startDate() != null, "A " + schedule + " schedule needs a startDate");
        break;
      case "once", "hourly", "daily":
        require(frequency.startDate() != null, "A " + schedule + " schedule needs a startDate");
        break;
      default:
        throw error(BAD_REQUEST,
            "frequency.schedule must be manual, once, hourly, daily, weekly, monthly or cron");
    }
    if (!isNullOrEmpty(frequency.timeZoneOffset())) {
      try {
        ZoneOffset.of(frequency.timeZoneOffset());
      }
      catch (DateTimeException e) {
        throw error(BAD_REQUEST, "Invalid timeZoneOffset: " + frequency.timeZoneOffset());
      }
    }
    return frequency;
  }

  private static void require(final boolean valid, final String message) {
    if (!valid) {
      throw error(BAD_REQUEST, message);
    }
  }

  private static WebApplicationMessageException error(final Status status, final String message) {
    return new WebApplicationMessageException(status, message, APPLICATION_JSON);
  }
}
