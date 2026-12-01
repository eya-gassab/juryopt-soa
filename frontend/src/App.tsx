import { Navigate, Route, Routes } from 'react-router-dom';
import { AppLayout } from './layout/AppLayout';
import { PlanningScreen } from './screens/PlanningScreen';
import { PublicationScreen } from './screens/PublicationScreen';
import { SlotsScreen } from './screens/SlotsScreen';
import { StudentsScreen } from './screens/StudentsScreen';
import { TeachersScreen } from './screens/TeachersScreen';

export function App() {
  return (
    <Routes>
      <Route element={<AppLayout />}>
        <Route index element={<Navigate to="/etudiants" replace />} />
        <Route path="/etudiants" element={<StudentsScreen />} />
        <Route path="/enseignants" element={<TeachersScreen />} />
        <Route path="/creneaux" element={<SlotsScreen />} />
        <Route path="/planning" element={<PlanningScreen />} />
        <Route path="/publication" element={<PublicationScreen />} />
        <Route path="*" element={<Navigate to="/etudiants" replace />} />
      </Route>
    </Routes>
  );
}

export default App;
