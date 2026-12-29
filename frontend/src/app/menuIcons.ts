import type { SvgIconComponent } from '@mui/icons-material';
import AddCircleOutlineIcon from '@mui/icons-material/AddCircleOutline';
import AdminPanelSettingsIcon from '@mui/icons-material/AdminPanelSettings';
import AssessmentIcon from '@mui/icons-material/Assessment';
import CalculateIcon from '@mui/icons-material/Calculate';
import CircleOutlinedIcon from '@mui/icons-material/CircleOutlined';
import CurrencyRupeeIcon from '@mui/icons-material/CurrencyRupee';
import DashboardIcon from '@mui/icons-material/Dashboard';
import DescriptionIcon from '@mui/icons-material/Description';
import HistoryIcon from '@mui/icons-material/History';
import HomeIcon from '@mui/icons-material/Home';
import PeopleIcon from '@mui/icons-material/People';
import PhoneIcon from '@mui/icons-material/Phone';
import PlaceOutlinedIcon from '@mui/icons-material/PlaceOutlined';
import ScheduleIcon from '@mui/icons-material/Schedule';
import ShieldIcon from '@mui/icons-material/Shield';
import StoreIcon from '@mui/icons-material/Store';
import TuneIcon from '@mui/icons-material/Tune';
import AccountBalanceWalletIcon from '@mui/icons-material/AccountBalanceWallet';

export const MENU_ICONS: Record<string, SvgIconComponent> = {
  home: HomeIcon,
  admin: AdminPanelSettingsIcon,
  calculate: CalculateIcon,
  people: PeopleIcon,
  shield: ShieldIcon,
  tune: TuneIcon,
  wallet: AccountBalanceWalletIcon,
  add_loan: AddCircleOutlineIcon,
  dashboard: DashboardIcon,
  document: DescriptionIcon,
  phone: PhoneIcon,
  place: PlaceOutlinedIcon,
  rupee: CurrencyRupeeIcon,
  store: StoreIcon,
  report: AssessmentIcon,
  schedule: ScheduleIcon,
  history: HistoryIcon,
  circle: CircleOutlinedIcon,
};

export function iconFor(name: string | null | undefined): SvgIconComponent {
  if (name && name in MENU_ICONS) {
    return MENU_ICONS[name];
  }
  return MENU_ICONS.circle;
}
