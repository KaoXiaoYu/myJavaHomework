import branding from '../../../项目配置/branding.json'

export const brand = Object.freeze(branding)
export const repositoryLabel = brand.repositoryUrl.replace(/^https?:\/\//, '')
