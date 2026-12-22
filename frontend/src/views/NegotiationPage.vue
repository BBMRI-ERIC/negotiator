<template>
  <div v-if="!loading">
    <PrimaryButton class="mb-3" @click="goBack()">
      <i class="bi bi-chevron-left" />
      Go back
    </PrimaryButton>
    <confirmation-modal
      id="abandonModal"
      :title="`Are you sure you want to ${selectedStatus ? selectedStatus.label.toLowerCase() : 'Unknown'} this Negotiation?`"
      text="Please confirm your action and, possibly, leave a comment"
      :message-enabled="true"
      @confirm="updateNegotiation"
    />
    <confirmation-modal
      id="negotiationUpdateModal"
      title="Negotiation update"
      text="Are you sure you want to update Negotiation"
      :message-enabled="false"
      @confirm="updateNegotiationPayload()"
    />

    <confirmation-modal
      id="negotiationDeleteModal"
      title="Negotiation delete"
      text="Are you sure you want to delete the Negotiation. All your data will be lost."
      :message-enabled="false"
      @confirm="deleteNegotiation()"
    />
    <confirmation-modal
      id="statusUpdateModal"
      :title="`Status update for ${selectedOrganization ? selectedOrganization.name : 'Unknown organization'}`"
      :text="`Are you sure you want to change the status of all ${selectedOrganization ? selectedOrganization.name : 'Unknown organization'} resources you represent in this Negotiation to ${selectedOrgStatus ? selectedOrgStatus.label : 'Unknown'}?`"
      :message-enabled="false"
      @confirm="updateOrganizationStatus"
    />
    <div class="row mt-4">
      <!-- Wrapping flex row: title + actions, then the draft notice, then status + meta line -->
      <div class="row-col-2 d-flex flex-wrap align-items-center column-gap-3">
        <h1
          class="fw-bold v-step-negotiation-0 negotiation-heading"
          :style="{ color: uiConfiguration.primaryTextColor, textTransform: 'uppercase' }"
        >
          <NegotiationTitle :title="getNegotiationTitle(negotiation?.payload)" :lines="2" />
        </h1>
        <NegotiationActions
          class="mb-2"
          :negotiation="negotiation"
          :possible-events="possibleEvents"
          :ui-configuration="uiConfiguration"
          :can-delete="canDelete"
          :is-admin="isAdmin"
          @assign-status="assignStatus"
          @download-attachment-from-link="downloadAttachmentFromLink"
          @collaborator-added="loadCollaborators()"
        />
        <p
          v-if="negotiation.status === 'DRAFT'"
          class="fw-bold alert alert-light w-100"
          :style="{ color: uiConfiguration.primaryTextColor }"
        >
          This Negotiation is currently saved as a draft. Please review and edit the information
          below to ensure accuracy and completeness before publishing.
        </p>
        <!-- Full width, so status + meta always start their own row under the title and actions -->
        <div class="w-100 d-flex flex-wrap align-items-center column-gap-3 row-gap-1">
          <UiBadge
            :class="getBadgeColor(negotiation.status) + ' py-2 v-step-negotiation-6'"
            :icon="getBadgeIcon(negotiation.status)"
            data-test="negotiation-status-badge"
          >
            {{ negotiation ? transformStatus(negotiation.status) : '' }}
          </UiBadge>
          <NegotiationDetails
            class="v-step-negotiation-3"
            data-test="negotiation-meta"
            :negotiation="negotiation"
            :author="author"
            :collaborators="collaborators"
            :ui-configuration="uiConfiguration"
            :is-admin="isAdmin"
            @collaborator-removed="loadCollaborators()"
            @update-display-id="updateDisplayId"
          />
        </div>
      </div>
      <div class="col-12 col-lg-8">
        <div
          class="rounded border my-3 v-step-negotiation-1"
          :style="{
            '--tab-color': uiConfiguration.secondaryTextColor,
            '--tab-active-color': uiConfiguration.primaryTextColor,
          }"
        >
          <div class="d-flex align-items-end border-bottom px-3 pt-1">
            <ul
              class="nav nav-tabs negotiation-tabs flex-nowrap border-bottom-0 flex-grow-1"
              role="tablist"
            >
              <li v-for="tab in tabs" :key="tab.id" class="nav-item" role="presentation">
                <button
                  :id="`negotiation-tab-${tab.id}`"
                  type="button"
                  class="nav-link fw-bold"
                  :class="{ active: activeTab === tab.id }"
                  role="tab"
                  :aria-selected="activeTab === tab.id"
                  :aria-controls="`negotiation-tab-pane-${tab.id}`"
                  :data-test="`negotiation-tab-${tab.id}`"
                  @click="selectTab(tab.id)"
                >
                  {{ tab.label }}
                </button>
              </li>
            </ul>
            <button
              v-if="negotiation?._links?.Update"
              type="button"
              class="btn status-box cursor-pointer flex-shrink-0 mb-2 ms-2"
              data-bs-toggle="modal"
              data-bs-target="#negotiationUpdateModal"
            >
              Edit <i class="bi bi-pencil-square cursor-pointer" />
            </button>
          </div>
          <div class="tab-content px-3 pb-3">
            <div
              v-for="(element, key) in negotiation.payload"
              :id="`negotiation-tab-pane-${key}`"
              :key="key"
              class="tab-pane"
              :class="{ active: activeTab === key }"
              role="tabpanel"
              :aria-labelledby="`negotiation-tab-${key}`"
              :data-test="`negotiation-tab-pane-${key}`"
            >
              <div
                v-for="(subelement, subelementkey) in element"
                :key="subelementkey"
                class="mt-3 payload-field"
              >
                <div class="me-2 fw-bold" :style="{ color: uiConfiguration.secondaryTextColor }">
                  {{ transformDashToSpace(subelementkey) }}
                </div>
                <span
                  v-if="isAttachment(subelement)"
                  :style="{ color: uiConfiguration.secondaryTextColor }"
                >
                  <span v-if="subelement.name" class="d-flex col">
                    <span class="text-truncate" :title="subelement.name">{{
                      subelement.name
                    }}</span>
                    <i
                      v-if="isAttachment(subelement)"
                      class="bi bi-download ms-1 cursor-pointer"
                      @click.prevent="downloadAttachment(subelement.id, subelement.name)"
                    />
                  </span>
                  <span v-else>
                    <div v-for="(choice, index) in subelement" :key="index">
                      {{ choice }}
                    </div>
                  </span>
                </span>
                <TruncatedText
                  v-else
                  class="text-break"
                  :style="{ color: uiConfiguration.secondaryTextColor, whiteSpace: 'pre-wrap' }"
                  >{{ translateTrueFalse(subelement) }}
                </TruncatedText>
              </div>
            </div>
            <div
              id="negotiation-tab-pane-attachments"
              class="tab-pane pt-3"
              :class="{ active: activeTab === 'attachments' }"
              role="tabpanel"
              aria-labelledby="negotiation-tab-attachments"
              data-test="negotiation-tab-pane-attachments"
            >
              <NegotiationAttachment
                v-for="attachment in attachments"
                :id="attachment.id"
                :key="attachment.id"
                class="mb-2"
                :name="attachment.name"
                :size="attachment.size"
                :content-type="attachment.contentType"
                :is-downloading="downloadingAttachments.has(attachment.id)"
                @download="downloadAttachment(attachment.id, attachment.name)"
              />
              <p v-if="attachments.length === 0" class="text-muted mb-0">No attachments</p>
            </div>
            <div
              id="negotiation-tab-pane-search-parameters"
              class="tab-pane pt-3"
              :class="{ active: activeTab === 'search-parameters' }"
              role="tabpanel"
              aria-labelledby="negotiation-tab-search-parameters"
              data-test="negotiation-tab-pane-search-parameters"
            >
              <pre v-if="negotiation?.humanReadable" class="mb-0">{{
                negotiation?.humanReadable
              }}</pre>
              <pre v-else class="text-muted mb-0">There are no data available</pre>
            </div>
          </div>
        </div>
        <div class="rounded border p-3 my-3" data-test="negotiation-resources">
          <div class="d-flex flex-row mb-3 justify-content-between">
            <div class="d-flex flex-row">
              <div
                data-bs-toggle="collapse"
                data-bs-target="#resourcesList"
                aria-controls="resourcesList"
                aria-expanded="true"
                type="button"
                title="The term Resource is abstract and can for example refer to biological samples, datasets or a service such as sequencing."
              >
                <span
                  class="fs-5 fw-bold mt-3"
                  :style="{ color: uiConfiguration.primaryTextColor }"
                >
                  <i class="bi bi-buildings mx-2" />
                  {{ $t('negotiationPage.organisations', Object.keys(organizationsById).length) }}
                  ({{ Object.keys(organizationsById).length }}) |
                  <i class="bi bi-box-seam" />
                  {{ $t('negotiationPage.resources', numberOfResources) }} ({{ numberOfResources }})
                </span>
              </div>
              <add-resources-button
                v-if="isAddResourcesButtonVisible"
                class="mb-1"
                :negotiation-id="negotiationId"
                @new-resources="reloadResources()"
              />
            </div>
            <div
              data-bs-toggle="collapse"
              data-bs-target="#resourcesList"
              aria-controls="resourcesList"
              aria-expanded="true"
              type="button"
              class="collections-header justify-content-end pt-1"
            >
              <i class="bi bi-chevron-down" />
              <i class="bi bi-chevron-up" />
            </div>
          </div>
          <div id="resourcesList" class="collapse show">
            <div class="involved-organizations-resources">
              <label
                v-if="Object.entries(representedOrganizationsById).length > 0"
                class="me-2 fw-bold"
                :style="{ color: uiConfiguration.secondaryTextColor }"
              >
                Involved
                {{
                  $t(
                    'negotiationPage.organisations',
                    Object.entries(representedOrganizationsById).length,
                  )
                }}/{{ $t('negotiationPage.resources', resources.length) }}
              </label>
              <div
                v-for="[orgId, org] in Object.entries(representedOrganizationsById)"
                :key="orgId"
              >
                <OrganizationContainer
                  :org-id="orgId"
                  :org="org"
                  :negotiation-id="negotiationId"
                  :resources="resources"
                  :resource-states="resourceStates"
                  :isAdmin="isAdmin"
                  @reload-resources="reloadResources()"
                  @update-org-status="assignOrgStatus"
                />
              </div>
            </div>
            <div class="not-involved-organizations-resources">
              <hr
                v-if="
                  Object.entries(representedOrganizationsById).length > 0 &&
                  Object.entries(notRepresentedOrganizationsById).length > 0
                "
              />
              <div
                v-for="[orgId, org] in Object.entries(notRepresentedOrganizationsById)"
                :key="orgId"
              >
                <OrganizationContainer
                  :org-id="orgId"
                  :org="org"
                  :negotiation-id="negotiationId"
                  :resources="resources"
                  :resource-states="resourceStates"
                  :isAdmin="isAdmin"
                  @reload-resources="reloadResources()"
                  @update-org-status="assignOrgStatus"
                />
              </div>
            </div>
          </div>
        </div>
      </div>
      <!-- Below lg the panel stacks under the content; from lg up it is a sticky side panel -->
      <div class="col-12 col-lg-4">
        <NegotiationPosts
          ref="negotiationPosts"
          v-if="negotiation"
          :negotiation="negotiation"
          :resources="resources"
          :organizations="organizationsById"
          :recipients="postsRecipients"
          :external-posts="posts"
          :timeline-events="timelineEvents"
          @new_attachment="retrieveAttachments()"
          class="v-step-negotiation-9"
        />
      </div>
    </div>
  </div>
  <div v-else class="d-flex justify-content-center flex-row">
    <div class="d-flex justify-content-center">
      <div class="spinner-border d-flex justify-content-center" role="status" />
      <div class="d-flex justify-content-center">
        <h4 class="mb-3 ms-3">Loading ...</h4>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onBeforeMount, onMounted, ref } from 'vue'
import NegotiationPosts from '@/components/NegotiationPosts.vue'
import ConfirmationModal from '@/components/modals/ConfirmationModal.vue'
import NegotiationAttachment from '@/components/NegotiationAttachment.vue'
import PrimaryButton from '@/components/ui/buttons/PrimaryButton.vue'
import OrganizationContainer from '@/components/OrganizationContainer.vue'
import { getBadgeColor, getBadgeIcon, transformStatus } from '../composables/utils.js'
import AddResourcesButton from '@/components/AddResourcesButton.vue'
import { useNegotiationPageStore } from '../store/negotiationPage.js'
import { useUserStore } from '../store/user.js'
import { useUiConfiguration } from '@/store/uiConfiguration.js'
import { useVueTourStore } from '@/store/vueTour'
import { useRoute, useRouter } from 'vue-router'
import NegotiationActions from '@/components/NegotiationActions.vue'
import NegotiationDetails from '@/components/NegotiationDetails.vue'
import { ROLES } from '@/config/consts.js'
import UiBadge from '@/components/ui/UiBadge.vue'
import TruncatedText from '@/components/ui/TruncatedText.vue'
import NegotiationTitle from '@/components/NegotiationTitle.vue'
import { getNegotiationTitle } from '@/utils/payload.js'
import { useFeatureFlags } from '@/composables/useFeatureFlags.js'

const { collaborators: collaboratorsEnabled } = useFeatureFlags()

const props = defineProps({
  negotiationId: {
    type: String,
    default: undefined,
  },
})

const uiConfigurationStore = useUiConfiguration()
const negotiation = ref(undefined)
const resources = ref([])
const possibleEvents = ref([])
const selectedStatus = ref(undefined)
const selectedOrganization = ref(undefined)
const selectedOrgStatus = ref(undefined)
const attachments = ref([])
const collaborators = ref([])
const downloadingAttachments = ref(new Set())
const isAddResourcesButtonVisible = ref(false)
const resourceStates = ref([])
const userStore = useUserStore()
const negotiationPageStore = useNegotiationPageStore()
const vueTourStore = useVueTourStore()
const router = useRouter()
const route = useRoute()
const negotiationPosts = ref(null)
const timelineEvents = ref([])

const uiConfiguration = computed(() => {
  return uiConfigurationStore.uiConfiguration?.theme
})

// Payload sections depend on the access form, so their tabs are built from the payload keys
const tabs = computed(() => {
  const payloadTabs = Object.keys(negotiation.value?.payload ?? {}).map((key) => ({
    id: key,
    label: transformDashToSpace(key).toUpperCase(),
  }))
  return [
    ...payloadTabs,
    { id: 'attachments', label: `ATTACHMENTS (${attachments.value.length})` },
    { id: 'search-parameters', label: 'SEARCH PARAMETERS' },
  ]
})

// The URL (?tab=) is the source of truth so reloads and shared links open the same tab;
// unknown or missing values fall back to the first tab
const activeTab = computed(() => {
  const requestedTab = route.query.tab
  return tabs.value.some((tab) => tab.id === requestedTab) ? requestedTab : tabs.value[0]?.id
})

// replace, not push: goBack() uses router.go(-1), which would otherwise step through tabs
function selectTab(tabId) {
  router.replace({ query: { ...route.query, tab: tabId } })
}

const getResources = computed(() => {
  return resources.value
})
const organizations = computed(() => {
  return Object.entries(organizationsById.value).map(([k, v]) => {
    return { externalId: k, name: v.name }
  })
})
const organizationsById = computed(() => {
  // Create a map of state ordinals for quick lookup
  const stateOrdinalMap = resourceStates.value.reduce((map, state) => {
    map[state.value] = state.ordinal
    return map
  }, {})

  return getResources.value.reduce((organizations, resource) => {
    const currentState = resource.currentState
    const currentOrdinal = stateOrdinalMap[currentState] || 0 // Default to 0 if no match found

    const orgId = resource.organization.externalId

    if (orgId in organizations) {
      // Push the resource to the organization's resources array
      organizations[orgId].resources.push(resource)

      // Check if the current resource state has a higher ordinal
      const orgStatusOrdinal = stateOrdinalMap[organizations[orgId].status] || 0
      if (currentOrdinal > orgStatusOrdinal) {
        organizations[orgId].status = currentState // Update org status to the one with the highest ordinal
      }

      // Check if the organization has at least one represented resource
      if (isResourceRepresented(resource)) {
        organizations[orgId].updatable = true
      }
    } else {
      // Add a new organization entry
      organizations[orgId] = {
        name: resource.organization.name,
        resources: [resource],
        status: currentState, // Set initial status
        updatable: isResourceRepresented(resource), // Set updateable to true if any resource is represented
      }
    }
    return organizations
  }, {})
})

const userInfo = computed(() => {
  return userStore.userInfo
})

const isAdmin = computed(() => {
  return userInfo.value.roles.includes(ROLES.ADMINISTRATOR)
})

const representedOrganizationsById = computed(() => {
  return Object.entries(organizationsById.value)
    .filter(
      ([, value]) => value.updatable === true && value.status !== 'REPRESENTATIVE_UNREACHABLE',
    )
    .reduce((acc, [key, value]) => ({ ...acc, [key]: value }), {})
})

const notRepresentedOrganizationsById = computed(() => {
  return Object.entries(organizationsById.value)
    .filter(
      ([, value]) => value.updatable === false || value.status === 'REPRESENTATIVE_UNREACHABLE',
    )
    .reduce((acc, [key, value]) => ({ ...acc, [key]: value }), {})
})

// Helper function to check if a resource is represented
function isResourceRepresented(resource) {
  for (const key in resource._links) {
    if (resource._links[key].title === 'Next Lifecycle event') {
      return true
    }
  }
  return false
}

const numberOfResources = computed(() => {
  return getResources.value.length
})

const postsRecipients = computed(() => {
  return organizations.value.map((org) => {
    return { id: org.externalId, name: org.name }
  })
})

function assignStatus(status) {
  selectedStatus.value = status
}

function assignOrgStatus(state, organization) {
  selectedOrgStatus.value = state
  selectedOrganization.value = organization
}

// Update the status of all resources the user represents in the selected organization
async function updateOrganizationStatus() {
  const data = {
    resourceIds: selectedOrganization.value.resources
      .filter(isResourceRepresented)
      .map((resource) => resource.id),
    state: selectedOrgStatus.value.value,
  }
  await negotiationPageStore.addResources(data, props.negotiationId)
  await reloadResources()
}

const author = computed(() => {
  return negotiation.value.author
})

const loading = computed(() => {
  return negotiation.value === undefined || resources.value.length === 0
})

onBeforeMount(async () => {
  await Promise.all([
    loadNegotiation(),
    loadResources(),
    reloadStates(),
    loadResourceStates(),
    loadTimeline(),
    retrieveAttachments(),
    loadCollaborators(),
  ])
})

onMounted(async () => {
  if (Object.keys(userStore.userInfo).length === 0) {
    await userStore.retrieveUser()
  }

  vueTourStore.isNegotiationVisible = true
})

async function retrieveAttachments() {
  await negotiationPageStore
    .retrieveAttachmentsByNegotiationId(props.negotiationId)
    .then((response) => {
      attachments.value = response
    })
}

function hasRightsToAddResources(links) {
  for (const key in links) {
    if (key === 'add_resources') {
      return true
    }
  }
  return false
}

function isAttachment(value) {
  return value instanceof Object
}

async function updateNegotiation(message) {
  await negotiationPageStore.updateNegotiationStatus(
    negotiation.value.id,
    selectedStatus.value.value,
    message,
  )
  await reloadResources()

  negotiationPosts.value.retrievePostsByNegotiationId()
}

function canDelete() {
  return (
    negotiation.value.status === 'DRAFT' &&
    (isAdmin.value || userInfo.value.subjectId === negotiation.value.author.subjectId)
  )
}

async function deleteNegotiation() {
  await negotiationPageStore.deleteNegotiation(negotiation.value.id).then(router.push('/'))
}

function updateDisplayId(newDisplayId) {
  negotiation.value.displayId = newDisplayId
}

function translateTrueFalse(value) {
  if (typeof value === 'boolean') {
    return value ? 'Yes' : 'No'
  }
  return value
}

async function loadNegotiation() {
  negotiation.value = await negotiationPageStore.retrieveNegotiationById(props.negotiationId)
}

async function loadResources() {
  const response = await negotiationPageStore.retrieveResourcesByNegotiationIdLinks(
    props.negotiationId,
  )
  const resourceList = response?._embedded?.resources
  if (resourceList !== undefined) {
    resources.value = resourceList
    isAddResourcesButtonVisible.value = hasRightsToAddResources(response._links)
  }
}

async function loadResourceStates() {
  resourceStates.value = (await negotiationPageStore.retrieveResourceAllStates()) ?? []
}

async function loadTimeline() {
  timelineEvents.value = await negotiationPageStore.retrieveNegotiationTimeline(props.negotiationId)
}

// Kept here rather than in the details component, because collaborators can be added from elsewhere
async function loadCollaborators() {
  if (!collaboratorsEnabled) {
    return
  }
  const result = await negotiationPageStore.retrieveCollaborators(props.negotiationId)
  // On failure, keep the list we already have
  if (result) {
    collaborators.value = result
  }
}

async function reloadResources() {
  // Resource state changes can move the negotiation itself (e.g. auto-conclude), so its
  // possible lifecycle events have to be refetched as well
  await Promise.all([loadResources(), loadNegotiation(), loadTimeline(), reloadStates()])
}

async function reloadStates() {
  possibleEvents.value = await negotiationPageStore.retrievePossibleEvents(props.negotiationId)
}

async function downloadAttachment(id, name) {
  try {
    downloadingAttachments.value.add(id)
    await negotiationPageStore.downloadAttachment(id, name)
  } catch (error) {
    console.error('Download failed:', error)
  } finally {
    downloadingAttachments.value.delete(id)
  }
}

function downloadAttachmentFromLink(href) {
  negotiationPageStore.downloadAttachmentFromLink(href)
}

function transformDashToSpace(text) {
  if (text) {
    return text.split('-').join(' ')
  }

  return ''
}

function updateNegotiationPayload() {
  router.push(`/edit/requests/${props.negotiationId}`)
}

function goBack() {
  if (router.options.history.state.back) {
    router.go(-1)
  } else {
    router.push({
      name: 'home',
    })
  }
}
</script>

<style scoped>
/* Keeps the request's answers at a readable line length on wide screens */
.payload-field {
  max-width: 70ch;
}

.collections-header[aria-expanded='true'] .bi-chevron-down {
  display: none;
}

.collections-header:not([aria-expanded]) .bi-chevron-up {
  display: none;
}

.collections-header[aria-expanded='false'] .bi-chevron-up {
  display: none;
}

.icon-smaller {
  font-size: 0.85em;
  position: relative;
  top: 2px;
  color: black;
}

.submission-text {
  color: green;
  opacity: 0.7;
}
.unpack:hover {
  background-color: lightgray;
  color: #212529;
}
.status-box:hover {
  background-color: lightgray;
  color: #212529;
}

.requirement-text {
  color: red;
  opacity: 0.7;
}

.lifecycle-text:hover {
  color: orange;
}

.abandon-text {
  color: #3c3c3d;
}

.nav-item.dropdown .dropdown-menu {
  min-width: 140px;
  max-width: 200px;
  background-color: #e7e7e7;
  border: 1px solid #dee2e6;
  border-radius: 0;
  box-shadow: none;
}

.nav-item.dropdown .dropdown-item {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  color: #495057;
  background-color: #e7e7e7;
}
.nav-item.dropdown .dropdown-item:hover,
.nav-item.dropdown .dropdown-item:focus {
  background-color: lightgray;
  color: #212529;
}
.abandon-text:hover {
  color: #dc3545;
}

/* Shares the first header line with the actions; drops below them only when narrower than 20rem */
.negotiation-heading {
  flex: 1 1 20rem;
  min-width: 0;
}

/* Tab colors come from the UI configuration via --tab-color / --tab-active-color on the card */
.negotiation-tabs {
  /* Lets the tab bar shrink next to the Edit button and scroll sideways instead of wrapping */
  min-width: 0;
  overflow-x: auto;
  overflow-y: hidden;
  scrollbar-width: thin;
}

.negotiation-tabs .nav-link {
  /* Bootstrap's -1px overlap would be clipped by the scroll container */
  margin-bottom: 0;
  border: none;
  border-bottom: 2px solid transparent;
  border-radius: 0;
  padding: 0.75rem 1rem;
  white-space: nowrap;
  color: var(--tab-color, #6c757d);
  background-color: transparent;
}

.negotiation-tabs .nav-link:hover {
  color: var(--tab-active-color, #0d6efd);
  background-color: #f8f9fa;
  border-bottom-color: var(--bs-border-color);
}

.negotiation-tabs .nav-link.active {
  color: var(--tab-active-color, #0d6efd);
  background-color: transparent;
  border-bottom-color: var(--tab-active-color, #0d6efd);
}

.negotiation-tabs .nav-link:focus-visible {
  /* Bootstrap's outer focus ring would be clipped too, so draw it inside */
  box-shadow: none;
  outline: 2px solid var(--tab-active-color, #0d6efd);
  outline-offset: -2px;
}

@media (max-width: 576px) {
  .negotiation-tabs .nav-link {
    padding: 0.5rem 0.75rem;
    font-size: 0.875rem;
  }
}
</style>
