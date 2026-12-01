import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  CalendarOff,
  Plus,
  Trash2,
  UserPlus,
  Users,
} from 'lucide-react';
import { useEffect, useMemo, useState, type FormEvent } from 'react';
import { ApiError } from '../api/client';
import { listSlots } from '../api/slots';
import {
  addTeacherUnavailability,
  createTeacher,
  deleteTeacherUnavailability,
  listTeachers,
  listTeacherUnavailabilities,
} from '../api/teachers';
import { useApiError } from '../hooks/useApiError';

export function TeachersScreen() {
  const queryClient = useQueryClient();
  const { formatError } = useApiError();

  const [code, setCode] = useState('');
  const [fullName, setFullName] = useState('');
  const [email, setEmail] = useState('');
  const [createError, setCreateError] = useState<string | null>(null);
  const [createSuccess, setCreateSuccess] = useState<string | null>(null);

  const [selectedTeacherCode, setSelectedTeacherCode] = useState<string>('');
  const [selectedSlotCode, setSelectedSlotCode] = useState<string>('');
  const [unavailError, setUnavailError] = useState<string | null>(null);

  const teachersQuery = useQuery({
    queryKey: ['teachers'],
    queryFn: listTeachers,
  });

  const slotsQuery = useQuery({
    queryKey: ['slots'],
    queryFn: listSlots,
  });

  const teachers = teachersQuery.data ?? [];

  useEffect(() => {
    if (!selectedTeacherCode && teachers.length > 0) {
      setSelectedTeacherCode(teachers[0].code);
    }
  }, [teachers, selectedTeacherCode]);

  const unavailabilitiesQuery = useQuery({
    queryKey: ['teacher-unavailabilities', selectedTeacherCode],
    queryFn: () => listTeacherUnavailabilities(selectedTeacherCode),
    enabled: Boolean(selectedTeacherCode),
  });

  const distinctSlotCodes = useMemo(() => {
    const slots = slotsQuery.data ?? [];
    return Array.from(new Set(slots.map((s) => s.slotCode))).sort((a, b) =>
      a.localeCompare(b),
    );
  }, [slotsQuery.data]);

  useEffect(() => {
    if (distinctSlotCodes.length === 0) {
      setSelectedSlotCode('');
    } else if (!distinctSlotCodes.includes(selectedSlotCode)) {
      setSelectedSlotCode(distinctSlotCodes[0]);
    }
  }, [distinctSlotCodes, selectedSlotCode]);

  const createTeacherMutation = useMutation({
    mutationFn: createTeacher,
    onSuccess: (created) => {
      setCode('');
      setFullName('');
      setEmail('');
      setCreateError(null);
      setCreateSuccess(
        `Enseignant ${created.code} (${created.fullName}) enregistré.`,
      );
      setSelectedTeacherCode(created.code);
      void queryClient.invalidateQueries({ queryKey: ['teachers'] });
    },
    onError: (error) => {
      setCreateSuccess(null);
      if (error instanceof ApiError && error.status === 409) {
        setCreateError('Code déjà utilisé');
        return;
      }
      setCreateError(formatError(error));
    },
  });

  const addUnavailMutation = useMutation({
    mutationFn: ({
      teacherCode,
      slotCode,
    }: {
      teacherCode: string;
      slotCode: string;
    }) => addTeacherUnavailability(teacherCode, slotCode),
    onSuccess: () => {
      setUnavailError(null);
      void queryClient.invalidateQueries({
        queryKey: ['teacher-unavailabilities', selectedTeacherCode],
      });
    },
    onError: (error) => {
      setUnavailError(formatError(error));
    },
  });

  const deleteUnavailMutation = useMutation({
    mutationFn: ({ teacherCode, id }: { teacherCode: string; id: number }) =>
      deleteTeacherUnavailability(teacherCode, id),
    onSuccess: () => {
      setUnavailError(null);
      void queryClient.invalidateQueries({
        queryKey: ['teacher-unavailabilities', selectedTeacherCode],
      });
    },
    onError: (error) => {
      setUnavailError(formatError(error));
    },
  });

  function handleCreateSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setCreateError(null);
    setCreateSuccess(null);
    const trimmedEmail = email.trim();
    createTeacherMutation.mutate({
      code: code.trim(),
      fullName: fullName.trim(),
      ...(trimmedEmail ? { email: trimmedEmail } : {}),
    });
  }

  function handleAddUnavailability(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!selectedTeacherCode || !selectedSlotCode) return;
    setUnavailError(null);
    addUnavailMutation.mutate({
      teacherCode: selectedTeacherCode,
      slotCode: selectedSlotCode,
    });
  }

  const selectedTeacher = teachers.find((t) => t.code === selectedTeacherCode);
  const unavailabilities = unavailabilitiesQuery.data ?? [];

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-xl font-semibold tracking-tight text-slate-900">
          2. Enseignants &amp; Indisponibilités
        </h2>
        <p className="mt-1 text-sm text-slate-500">
          Gérez le référentiel des enseignants et déclarez leurs créneaux
          d&apos;indisponibilité avant la génération du planning.
        </p>
      </div>

      {/* (a) Formulaire de création */}
      <section className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
        <div className="mb-4 flex items-center gap-2">
          <UserPlus className="h-5 w-5 text-indigo-600" />
          <h3 className="text-base font-semibold text-slate-900">
            Ajouter un enseignant
          </h3>
        </div>

        <form
          onSubmit={handleCreateSubmit}
          className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4"
        >
          <div>
            <label
              htmlFor="teacher-code"
              className="block text-xs font-medium text-slate-700"
            >
              Code (format PROF-NN) *
            </label>
            <input
              id="teacher-code"
              type="text"
              required
              placeholder="PROF-15"
              value={code}
              onChange={(e) => setCode(e.target.value)}
              className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900 placeholder:text-slate-400 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500"
            />
          </div>

          <div>
            <label
              htmlFor="teacher-name"
              className="block text-xs font-medium text-slate-700"
            >
              Nom complet *
            </label>
            <input
              id="teacher-name"
              type="text"
              required
              placeholder="Sami Trabelsi"
              value={fullName}
              onChange={(e) => setFullName(e.target.value)}
              className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900 placeholder:text-slate-400 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500"
            />
          </div>

          <div className="sm:col-span-2">
            <label
              htmlFor="teacher-email"
              className="block text-xs font-medium text-slate-700"
            >
              Adresse e-mail
            </label>
            <div className="mt-1 flex gap-2">
              <input
                id="teacher-email"
                type="email"
                placeholder="sami.trabelsi@fsm-demo.example"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900 placeholder:text-slate-400 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500"
              />
              <button
                type="submit"
                disabled={createTeacherMutation.isPending}
                className="inline-flex shrink-0 items-center gap-1.5 rounded-lg bg-indigo-600 px-4 py-2 text-sm font-medium text-white shadow-sm transition-colors hover:bg-indigo-700 disabled:opacity-50"
              >
                <Plus className="h-4 w-4" />
                {createTeacherMutation.isPending ? 'Création…' : 'Créer'}
              </button>
            </div>
          </div>
        </form>

        {createError && (
          <div className="mt-3 rounded-lg border border-rose-200 bg-rose-50 px-4 py-2.5 text-sm text-rose-700">
            {createError}
          </div>
        )}

        {createSuccess && (
          <div className="mt-3 rounded-lg border border-emerald-200 bg-emerald-50 px-4 py-2.5 text-sm text-emerald-800">
            {createSuccess}
          </div>
        )}
      </section>

      {/* (b) Liste des enseignants + (c) Indisponibilités */}
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
        <section className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm lg:col-span-7">
          <div className="mb-4 flex items-center justify-between gap-2">
            <div className="flex items-center gap-2">
              <Users className="h-5 w-5 text-indigo-600" />
              <h3 className="text-base font-semibold text-slate-900">
                Enseignants ({teachers.length})
              </h3>
            </div>
            <span className="text-xs text-slate-500">
              Sélectionnez une ligne pour gérer ses indisponibilités
            </span>
          </div>

          <div className="overflow-x-auto rounded-lg border border-slate-200">
            <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
              <thead className="bg-slate-50 text-xs font-semibold uppercase tracking-wide text-slate-500">
                <tr>
                  <th className="px-4 py-2.5">Code</th>
                  <th className="px-4 py-2.5">Nom</th>
                  <th className="px-4 py-2.5">E-mail</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-200 bg-white">
                {teachersQuery.isLoading ? (
                  <tr>
                    <td
                      colSpan={3}
                      className="px-4 py-8 text-center text-sm text-slate-500"
                    >
                      Chargement des enseignants…
                    </td>
                  </tr>
                ) : teachersQuery.isError ? (
                  <tr>
                    <td
                      colSpan={3}
                      className="px-4 py-8 text-center text-sm text-rose-600"
                    >
                      {formatError(teachersQuery.error)}
                    </td>
                  </tr>
                ) : teachers.length === 0 ? (
                  <tr>
                    <td
                      colSpan={3}
                      className="px-4 py-8 text-center text-sm text-slate-500"
                    >
                      Aucun enseignant enregistré.
                    </td>
                  </tr>
                ) : (
                  teachers.map((teacher) => {
                    const isSelected = teacher.code === selectedTeacherCode;
                    return (
                      <tr
                        key={teacher.id}
                        onClick={() => {
                          setUnavailError(null);
                          setSelectedTeacherCode(teacher.code);
                        }}
                        className={`cursor-pointer transition-colors ${
                          isSelected
                            ? 'bg-indigo-50/70'
                            : 'hover:bg-slate-50/80'
                        }`}
                      >
                        <td className="whitespace-nowrap px-4 py-3 font-mono text-xs font-semibold text-slate-900">
                          <span
                            className={`inline-flex items-center rounded-md px-2 py-0.5 ${
                              isSelected
                                ? 'bg-indigo-600 text-white'
                                : 'bg-slate-100 text-slate-800'
                            }`}
                          >
                            {teacher.code}
                          </span>
                        </td>
                        <td className="whitespace-nowrap px-4 py-3 font-medium text-slate-900">
                          {teacher.fullName}
                        </td>
                        <td className="whitespace-nowrap px-4 py-3 text-xs text-slate-500">
                          {teacher.email || '—'}
                        </td>
                      </tr>
                    );
                  })
                )}
              </tbody>
            </table>
          </div>
        </section>

        <section className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm lg:col-span-5">
          <div className="mb-4 flex items-center gap-2">
            <CalendarOff className="h-5 w-5 text-indigo-600" />
            <div>
              <h3 className="text-base font-semibold text-slate-900">
                Indisponibilités
                {selectedTeacher ? ` — ${selectedTeacher.code}` : ''}
              </h3>
              {selectedTeacher && (
                <p className="text-xs text-slate-500">
                  {selectedTeacher.fullName}
                </p>
              )}
            </div>
          </div>

          {!selectedTeacher ? (
            <p className="rounded-lg border border-dashed border-slate-200 bg-slate-50 px-4 py-6 text-center text-sm text-slate-500">
              Sélectionnez un enseignant pour consulter ou ajouter des
              indisponibilités.
            </p>
          ) : (
            <div className="space-y-4">
              <form onSubmit={handleAddUnavailability} className="space-y-2">
                <label
                  htmlFor="unavail-slot-select"
                  className="block text-xs font-medium text-slate-700"
                >
                  Créneau d&apos;indisponibilité
                </label>
                <div className="flex gap-2">
                  <select
                    id="unavail-slot-select"
                    value={selectedSlotCode}
                    onChange={(e) => setSelectedSlotCode(e.target.value)}
                    disabled={distinctSlotCodes.length === 0}
                    className="w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500 disabled:bg-slate-100 disabled:text-slate-500"
                  >
                    {distinctSlotCodes.length === 0 ? (
                      <option value="">
                        Aucun créneau existant (créez-en dans Créneaux)
                      </option>
                    ) : (
                      distinctSlotCodes.map((slotCode) => (
                        <option key={slotCode} value={slotCode}>
                          {slotCode}
                        </option>
                      ))
                    )}
                  </select>
                  <button
                    type="submit"
                    disabled={
                      !selectedSlotCode || addUnavailMutation.isPending
                    }
                    className="shrink-0 rounded-lg bg-indigo-600 px-3.5 py-2 text-sm font-medium text-white shadow-sm transition-colors hover:bg-indigo-700 disabled:cursor-not-allowed disabled:opacity-50"
                  >
                    {addUnavailMutation.isPending ? 'Ajout…' : 'Ajouter'}
                  </button>
                </div>
              </form>

              {unavailError && (
                <div className="rounded-lg border border-rose-200 bg-rose-50 px-3.5 py-2 text-xs text-rose-700">
                  {unavailError}
                </div>
              )}

              <div className="overflow-x-auto rounded-lg border border-slate-200">
                <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
                  <thead className="bg-slate-50 text-xs font-semibold uppercase tracking-wide text-slate-500">
                    <tr>
                      <th className="px-4 py-2">Créneau</th>
                      <th className="px-4 py-2 text-right">Action</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-200 bg-white">
                    {unavailabilitiesQuery.isLoading ? (
                      <tr>
                        <td
                          colSpan={2}
                          className="px-4 py-6 text-center text-xs text-slate-500"
                        >
                          Chargement…
                        </td>
                      </tr>
                    ) : unavailabilitiesQuery.isError ? (
                      <tr>
                        <td
                          colSpan={2}
                          className="px-4 py-6 text-center text-xs text-rose-600"
                        >
                          {formatError(unavailabilitiesQuery.error)}
                        </td>
                      </tr>
                    ) : unavailabilities.length === 0 ? (
                      <tr>
                        <td
                          colSpan={2}
                          className="px-4 py-6 text-center text-xs text-slate-500"
                        >
                          Aucune indisponibilité déclarée pour{' '}
                          {selectedTeacher.code}.
                        </td>
                      </tr>
                    ) : (
                      unavailabilities.map((item) => {
                        const isDeleting =
                          deleteUnavailMutation.isPending &&
                          deleteUnavailMutation.variables?.id === item.id;
                        return (
                          <tr key={item.id} className="hover:bg-slate-50/60">
                            <td className="whitespace-nowrap px-4 py-2.5 font-mono text-xs font-medium text-slate-800">
                              {item.slotCode}
                            </td>
                            <td className="whitespace-nowrap px-4 py-2.5 text-right">
                              <button
                                type="button"
                                disabled={isDeleting}
                                onClick={() =>
                                  deleteUnavailMutation.mutate({
                                    teacherCode: selectedTeacher.code,
                                    id: item.id,
                                  })
                                }
                                className="inline-flex items-center gap-1 rounded-md border border-slate-200 px-2.5 py-1 text-xs font-medium text-slate-600 hover:border-rose-200 hover:bg-rose-50 hover:text-rose-700 disabled:opacity-50"
                              >
                                <Trash2 className="h-3.5 w-3.5" />
                                Supprimer
                              </button>
                            </td>
                          </tr>
                        );
                      })
                    )}
                  </tbody>
                </table>
              </div>
            </div>
          )}
        </section>
      </div>
    </div>
  );
}
