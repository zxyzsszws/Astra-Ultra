import type { AxiosRequestConfig } from 'axios'
import type { components, operations } from './generated'
import { isConversationDetail } from './conversation'
import { isConversationPage, authHeaders, isRecord, isUserProfile, isUserSummary, request } from './client'

type Schemas = components['schemas']

export type ListDirectoryUsersQuery = NonNullable<operations['listDirectoryUsers']['parameters']['query']>
export type ListGroupsQuery = NonNullable<operations['listGroups']['parameters']['query']>
export type Department = Schemas['Department']
export type UserPage = Schemas['UserPage']
export type ConversationPage = Schemas['ConversationPage']
export type ConversationDetail = Schemas['ConversationDetail']
export type UserProfile = Schemas['UserProfile']

function isInteger(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value)
}

function isString(value: unknown): value is string {
  return typeof value === 'string'
}

function isDepartment(value: unknown): value is Department {
  return (
    isRecord(value) &&
    isInteger(value.id) &&
    isString(value.name) &&
    isInteger(value.sortOrder) &&
    isInteger(value.memberCount) &&
    value.memberCount >= 0
  )
}

function isUserPage(value: unknown): value is UserPage {
  return (
    isRecord(value) &&
    Array.isArray(value.items) &&
    value.items.every((user) => isUserSummary(user) && user.id > 0 && user.role !== 'ADMIN') &&
    isInteger(value.page) &&
    value.page >= 1 &&
    isInteger(value.pageSize) &&
    value.pageSize > 0 &&
    isInteger(value.total) &&
    value.total >= 0
  )
}

function config(token: string, signal?: AbortSignal): AxiosRequestConfig {
  return { headers: authHeaders(token), signal }
}

export function listDepartments(token: string, signal?: AbortSignal): Promise<Department[]> {
  return request<Department[]>(
    { ...config(token, signal), method: 'GET', url: '/directory/departments' },
    (value): value is Department[] => Array.isArray(value) && value.every(isDepartment),
  )
}

export function listDirectoryUsers(
  token: string,
  query?: ListDirectoryUsersQuery,
  signal?: AbortSignal,
): Promise<UserPage> {
  return request<UserPage>(
    { ...config(token, signal), method: 'GET', url: '/directory/users', params: query },
    isUserPage,
  )
}

export function getUserProfile(token: string, userId: number, signal?: AbortSignal): Promise<UserProfile> {
  return request<UserProfile>(
    { ...config(token, signal), method: 'GET', url: `/directory/users/${userId}` },
    (value): value is UserProfile => isUserProfile(value) && value.id === userId && value.role !== 'ADMIN',
  )
}

export function listGroups(
  token: string,
  query?: ListGroupsQuery,
  signal?: AbortSignal,
): Promise<ConversationPage> {
  return request<ConversationPage>(
    { ...config(token, signal), method: 'GET', url: '/directory/groups', params: query },
    (value): value is ConversationPage =>
      isConversationPage(value) && value.items.every((group) => group.type === 'GROUP' && group.id > 0),
  )
}

export function openDirectConversation(
  token: string,
  userId: number,
  signal?: AbortSignal,
): Promise<ConversationDetail> {
  return request<ConversationDetail>(
    {
      ...config(token, signal),
      method: 'POST',
      url: '/conversations/direct',
      data: { userId },
    },
    (value): value is ConversationDetail =>
      isConversationDetail(value) &&
      value.type === 'DIRECT' &&
      value.id > 0 &&
      value.members.some(
        (member) => member.id === userId && member.role !== 'ADMIN' && member.status === 'ACTIVE',
      ),
  )
}

export const directoryApi = {
  listDepartments,
  listDirectoryUsers,
  getUserProfile,
  listGroups,
  openDirectConversation,
}
