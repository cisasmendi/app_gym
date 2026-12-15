export function load ({ locals }) {
  return {
    user: locals.user ?? null,
    me: locals.me ?? null,
    owners: locals.owners ?? [],
    gyms: locals.gyms ?? [],
    gym: locals.gym ?? null,
    gymId: locals.gym ? locals.gym.gymId : null,
  }
}
