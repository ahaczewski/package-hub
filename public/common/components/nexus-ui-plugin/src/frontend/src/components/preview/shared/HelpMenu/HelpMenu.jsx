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

/**
 * Shared HelpMenu for both self-hosted and cloud Preview UI headers.
 *
 * Discipline: differences between distributions live in this file, at the point of
 * difference, guarded by useIsCloud() with a comment stating why. Default is to render
 * on both distributions. Silent absence is how the pre-consolidation regression hid
 * for months (NEXUS-54847) - prefer a visible mistake over a silent one.
 *
 * Deliberate differences:
 * - Version label: self-hosted only. Cloud tenants do not choose a version, so
 *   showing one invites questions the customer cannot act on.
 * - Documentation link: self-hosted appends major.minor to /docs/, cloud uses the
 *   unversioned /docs endpoint for the same reason.
 * - Release Notes, Knowledge Base, Guides, Community, Issue Tracker, About, Support:
 *   rendered on both distributions.
 */

import React, {useState, useEffect} from 'react';
import {DropdownMenu, Flex, IconButton, Text} from '@radix-ui/themes';
import {HelpCircle, ExternalLink} from 'lucide-react';
import {ExtJS} from '../../../../interface/ExtJS';
import {Tooltip, usePortalContainer} from '../Tooltip';
import {useIsCloud} from '../hooks';
import {AboutModal} from '../AboutModal';
import {getEditionDisplayName, EDITION_ID_STATE_KEY} from '../../../../interface/editionUtils';

const baseUrl = 'https://links.sonatype.com/products/nexus';

function buildUrl(path) {
  return `${baseUrl}/${path}`;
}

export default function HelpMenu() {
  const portalContainer = usePortalContainer();
  const isCloud = useIsCloud();

  // Regular useState (not ExtJS.useState) to avoid hooks issues during logout.
  const [version, setVersion] = useState('');
  const [edition, setEdition] = useState('');
  const [buildRevision, setBuildRevision] = useState('');
  const [buildTimestamp, setBuildTimestamp] = useState('');
  const [aboutOpen, setAboutOpen] = useState(false);

  useEffect(() => {
    try {
      const state = ExtJS.state();
      if (state) {
        const status = state.getValue('status') || {};
        setVersion(status.version || '');
        // status.edition is the backend short name (PROPLUS); map the edition id to its display name instead.
        setEdition(getEditionDisplayName(state.getValue(EDITION_ID_STATE_KEY)));
        setBuildRevision(status.buildRevision || '');
        setBuildTimestamp(status.buildTimestamp || '');
      }
    } catch (e) {
      setVersion('');
      setEdition('');
      setBuildRevision('');
      setBuildTimestamp('');
    }
  }, []);

  const getVersionMajorMinor = () => {
    const match = version.match(/^(\d+\.\d+)/);
    return match ? match[1] : '';
  };

  const versionSegment = getVersionMajorMinor();
  const documentationPath = isCloud || !versionSegment ? 'docs' : `docs/${versionSegment}`;
  const documentationUrl = buildUrl(documentationPath);
  const releaseNotesUrl = 'https://links.sonatype.com/products/nxrm3/release-notes';
  const knowledgeBaseUrl = buildUrl('kb');
  const guidesUrl = 'https://links.sonatype.com/products/nxrm3/guides';
  const communityUrl = buildUrl('community');
  const issueTrackerUrl = buildUrl('issues');
  const supportUrl = buildUrl('support');

  return (
    <>
    <DropdownMenu.Root>
      <Tooltip content="Help & Documentation">
        <DropdownMenu.Trigger>
          <IconButton variant="outline" size="2" color="gray" aria-label="Help & Documentation">
            <HelpCircle size={16} />
          </IconButton>
        </DropdownMenu.Trigger>
      </Tooltip>

      <DropdownMenu.Content align="end" container={portalContainer} color="gray" variant="soft">
        <DropdownMenu.Item onSelect={() => setAboutOpen(true)}>
          <Flex align="center" justify="start" gap="3">
            <Text size="2">About</Text>
          </Flex>
        </DropdownMenu.Item>

        <DropdownMenu.Item asChild>
          <a href={documentationUrl} target="_blank" rel="noopener noreferrer">
            <Flex align="center" justify="start" gap="3">
              <Text size="2">Documentation</Text>
              <ExternalLink size={16} />
            </Flex>
          </a>
        </DropdownMenu.Item>

        <DropdownMenu.Item asChild>
          <a href={releaseNotesUrl} target="_blank" rel="noopener noreferrer">
            <Flex align="center" justify="start" gap="3">
              <Text size="2">Release Notes</Text>
              <ExternalLink size={16} />
            </Flex>
          </a>
        </DropdownMenu.Item>

        <DropdownMenu.Item asChild>
          <a href={knowledgeBaseUrl} target="_blank" rel="noopener noreferrer">
            <Flex align="center" justify="start" gap="3">
              <Text size="2">Knowledge Base</Text>
              <ExternalLink size={16} />
            </Flex>
          </a>
        </DropdownMenu.Item>

        <DropdownMenu.Item asChild>
          <a href={guidesUrl} target="_blank" rel="noopener noreferrer">
            <Flex align="center" justify="start" gap="3">
              <Text size="2">Sonatype Guides</Text>
              <ExternalLink size={16} />
            </Flex>
          </a>
        </DropdownMenu.Item>

        <DropdownMenu.Separator />

        <DropdownMenu.Item asChild>
          <a href={communityUrl} target="_blank" rel="noopener noreferrer">
            <Flex align="center" justify="start" gap="3">
              <Text size="2">Community</Text>
              <ExternalLink size={16} />
            </Flex>
          </a>
        </DropdownMenu.Item>

        <DropdownMenu.Item asChild>
          <a href={issueTrackerUrl} target="_blank" rel="noopener noreferrer">
            <Flex align="center" justify="start" gap="3">
              <Text size="2">Issue Tracker</Text>
              <ExternalLink size={16} />
            </Flex>
          </a>
        </DropdownMenu.Item>

        <DropdownMenu.Separator />

        <DropdownMenu.Item asChild>
          <a href={supportUrl} target="_blank" rel="noopener noreferrer">
            <Flex align="center" justify="start" gap="3">
              <Text size="2">Support</Text>
              <ExternalLink size={16} />
            </Flex>
          </a>
        </DropdownMenu.Item>

        {!isCloud && (
          <>
            <DropdownMenu.Separator />
            <DropdownMenu.Label>
              <Text size="1" color="gray">
                Version: {version}
              </Text>
            </DropdownMenu.Label>
          </>
        )}
      </DropdownMenu.Content>
    </DropdownMenu.Root>

    <AboutModal
      open={aboutOpen}
      onOpenChange={setAboutOpen}
      isCloud={isCloud}
      version={version}
      edition={edition}
      buildRevision={buildRevision}
      buildTimestamp={buildTimestamp}
    />
    </>
  );
}
