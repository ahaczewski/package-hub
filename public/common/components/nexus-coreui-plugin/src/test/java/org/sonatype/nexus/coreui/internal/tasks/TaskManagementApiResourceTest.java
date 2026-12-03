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

import java.util.Date;
import java.util.Map;

import org.sonatype.nexus.api.extdirect.common.tasks.TaskComponentSupport;
import org.sonatype.nexus.api.extdirect.common.tasks.TaskXO;
import org.sonatype.nexus.coreui.internal.tasks.TaskManagementApiResource.FrequencyXO;
import org.sonatype.nexus.coreui.internal.tasks.TaskManagementApiResource.TaskRequestXO;
import org.sonatype.nexus.rest.WebApplicationMessageException;
import org.sonatype.nexus.scheduling.TaskInfo;
import org.sonatype.nexus.scheduling.TaskNotificationCondition;
import org.sonatype.nexus.scheduling.TaskScheduler;
import org.sonatype.nexus.testcommon.extensions.AuthenticationExtension;
import org.sonatype.nexus.testcommon.extensions.AuthenticationExtension.WithUser;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@ExtendWith(AuthenticationExtension.class)
@WithUser
class TaskManagementApiResourceTest
{
  @Mock
  private TaskComponentSupport tasks;

  @Mock(answer = Answers.RETURNS_DEEP_STUBS)
  private TaskScheduler taskScheduler;

  @Mock(answer = Answers.RETURNS_DEEP_STUBS)
  private TaskInfo visible;

  @Mock(answer = Answers.RETURNS_DEEP_STUBS)
  private TaskInfo hidden;

  private TaskManagementApiResource underTest;

  @BeforeEach
  void setUp() {
    lenient().when(visible.getConfiguration().isVisible()).thenReturn(true);
    lenient().when(taskScheduler.getTaskById("visible")).thenReturn(visible);
    lenient().when(taskScheduler.getTaskById("hidden")).thenReturn(hidden);
    lenient().when(taskScheduler.getTaskById("missing")).thenReturn(null);
    underTest = new TaskManagementApiResource(tasks, taskScheduler);
  }

  @Test
  void updatesWeeklySchedule() throws Exception {
    underTest.update("visible", request(new FrequencyXO("weekly", 1000L, "+02:00", new Integer[]{1, 3}, null)));

    TaskXO task = updated();
    assertEquals("visible", task.getId());
    assertEquals("weekly", task.getSchedule());
    assertEquals(new Date(1000), task.getStartDate());
    assertEquals("+02:00", task.getTimeZoneOffset());
    assertArrayEquals(new Integer[]{1, 3}, task.getRecurringDays());
    assertEquals(TaskNotificationCondition.FAILURE, task.getNotificationCondition());
  }

  @Test
  void cronScheduleNeedsNoStartDateOrTimeZone() throws Exception {
    underTest.update("visible", request(new FrequencyXO("cron", null, null, null, "0 0 1 * * ?")));

    TaskXO task = updated();
    assertEquals("advanced", task.getSchedule());
    assertNotNull(task.getTimeZoneOffset());
  }

  @ParameterizedTest
  @ValueSource(strings = {"once", "hourly", "daily", "weekly", "monthly", "cron", "sometimes"})
  void rejectsIncompleteSchedules(final String schedule) throws Exception {
    assertStatus(400, () -> underTest.update("visible", request(new FrequencyXO(schedule, null, null, null, null))));
    verify(tasks, never()).update(any());
  }

  @Test
  void rejectsInvalidCronExpressionAndTimeZone() {
    when(taskScheduler.getScheduleFactory().cron(any(), eq("nonsense"))).thenThrow(new IllegalArgumentException("bad"));

    assertStatus(400,
        () -> underTest.update("visible", request(new FrequencyXO("cron", null, null, null, "nonsense"))));
    assertStatus(400, () -> underTest.update("visible", request(new FrequencyXO("daily", 1L, "bad", null, null))));
  }

  @Test
  void rejectsMissingSchedule() {
    assertStatus(400, () -> underTest.update("visible", request(null)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"hidden", "missing"})
  void hidesInternalTasks(final String id) {
    assertStatus(404, () -> underTest.update(id, request(new FrequencyXO("manual", null, null, null, null))));
    assertStatus(404, () -> underTest.delete(id));
    verify(tasks, never()).remove(any());
  }

  @Test
  void rejectsUnknownType() {
    assertStatus(400, () -> underTest.create(request(new FrequencyXO("manual", null, null, null, null))));
  }

  private TaskXO updated() throws Exception {
    ArgumentCaptor<TaskXO> task = ArgumentCaptor.forClass(TaskXO.class);
    verify(tasks).update(task.capture());
    return task.getValue();
  }

  private static TaskRequestXO request(final FrequencyXO frequency) {
    return new TaskRequestXO("type", "name", true, null, null, frequency, Map.of());
  }

  private static void assertStatus(final int status, final Executable call) {
    assertEquals(status, assertThrows(WebApplicationMessageException.class, call).getResponse().getStatus());
  }
}
