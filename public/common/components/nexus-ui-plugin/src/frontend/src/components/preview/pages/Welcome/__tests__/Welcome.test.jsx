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
import React from 'react';
import {render, screen} from '@testing-library/react';
import {Theme} from '@radix-ui/themes';
import '@testing-library/jest-dom';
import Welcome from '../Welcome';
import {isFeatureEnabled} from '../../../config/featureFlags';

jest.mock('../../../config/featureFlags', () => ({
  isFeatureEnabled: jest.fn(),
}));

const mockStateService = {go: jest.fn()};
let mockParams = {};
jest.mock('@uirouter/react', () => ({
  useRouter: () => ({
    globals: {params: mockParams},
    stateService: mockStateService,
  }),
}));

jest.mock('@xstate/react', () => ({
  useMachine: () => [
    {matches: () => false, context: {data: {}}},
    jest.fn(),
  ],
}));

jest.mock('../../../../../interface/ExtJS', () => ({
  ExtJS: {
    useUser: jest.fn().mockReturnValue({userId: 'admin', administrator: true}),
    useStatus: jest.fn().mockReturnValue({version: '3.90.0', edition: 'PRO'}),
    useLicense: jest.fn().mockReturnValue({daysToExpiry: 365}),
    // Mirror the real reactive hook: evaluate the getter immediately.
    usePermission: (fn) => fn(),
    checkPermission: jest.fn(() => true),
    state: jest.fn().mockReturnValue({
      getValue: jest.fn().mockReturnValue(false),
      getUser: jest.fn().mockReturnValue({id: 'admin'}),
    }),
  },
}));

jest.mock('../../../../../interface/urlUtil', () => ({toURIParams: () => ''}));
jest.mock('../../../../../interface/versionUtil', () => ({getVersionMajorMinor: () => '3.0'}));
jest.mock('../../../../pages/user/Welcome/WelcomeMachine', () => ({__esModule: true, default: {}}));

jest.mock('../../../shared', () => ({
  LoadingState: ({message}) => <div>{message}</div>,
  ErrorState: ({message}) => <div>{message}</div>,
  ErrorBoundary: ({children}) => <>{children}</>,
}));

jest.mock('../dashboard', () => ({
  RepositoriesByFormatPanel: () => <div data-testid="repos-by-format" />,
  QuickActionStatsPanel: () => <div data-testid="quick-action-stats" />,
  useRepositoriesByFormat: () => ({data: [], loading: false, error: null, refetch: jest.fn()}),
}));

jest.mock('../OutreachActions', () => {
  const {forwardRef} = require('react');
  return {
    __esModule: true,
    default: forwardRef(function MockOutreachActions(_props, _ref) {
      return <div data-testid="outreach-actions" />;
    }),
  };
});

jest.mock('../MalwareStatusCard', () => ({
  __esModule: true,
  default: () => <div data-testid="malware-card" />,
}));

jest.mock('../HealthCheckStatusCard', () => ({
  __esModule: true,
  default: () => <div data-testid="hc-card" />,
}));

jest.mock('../../../shared/security/MalwareBanner', () => ({
  __esModule: true,
  default: () => <div data-testid="malware-banner" />,
}));

const {ExtJS} = require('../../../../../interface/ExtJS');

// NEXUS-54212: The dashboard "Repository Security" section renders a Health Check card
// backed by GET /service/rest/internal/ui/healthcheck/summary, which requires
// nexus:healthcheck:read. Without it the card surfaced a raw "Request failed with status
// code 403". The section must be hidden entirely for users lacking that permission, so it
// matches Classic (which never shows repository-security status to unpermitted users).
describe('Welcome dashboard tabs', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    ExtJS.useUser.mockReturnValue({userId: 'admin', administrator: true});
    ExtJS.checkPermission.mockReturnValue(true);
  });

  it('shows the Overview tab when the URL names a tab that does not exist', () => {
    mockParams = {tab: 'usage-metrics'};

    render(<Theme><Welcome /></Theme>);

    expect(screen.getByRole('tab', {name: /Overview/, selected: true})).toBeInTheDocument();
  });
});

describe('Welcome dashboard — Repository Security section gating', () => {
  const renderWelcome = () => render(<Theme><Welcome /></Theme>);

  beforeEach(() => {
    jest.clearAllMocks();
    mockParams = {};
    ExtJS.useUser.mockReturnValue({userId: 'admin', administrator: true});
    ExtJS.checkPermission.mockReturnValue(true);
    isFeatureEnabled.mockReturnValue(false);
  });

  it('shows the Repository Security section when the user has nexus:healthcheck:read', () => {
    ExtJS.checkPermission.mockReturnValue(true);

    renderWelcome();

    expect(screen.getByText('Repository Security')).toBeInTheDocument();
    expect(screen.getByTestId('hc-card')).toBeInTheDocument();
    expect(screen.getByTestId('malware-card')).toBeInTheDocument();
  });

  it('hides the Repository Security section when the user lacks nexus:healthcheck:read', () => {
    ExtJS.checkPermission.mockReturnValue(false);

    renderWelcome();

    expect(screen.queryByText('Repository Security')).not.toBeInTheDocument();
    expect(screen.queryByTestId('hc-card')).not.toBeInTheDocument();
    expect(screen.queryByTestId('malware-card')).not.toBeInTheDocument();
    // The Malware banner is separate from the gated section and remains visible.
    expect(screen.getByTestId('malware-banner')).toBeInTheDocument();
  });
});
