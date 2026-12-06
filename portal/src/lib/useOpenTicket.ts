import { useSearchParams } from "react-router";

/** Opens the ticket drawer: the ticket id goes in the URL (?ticket=), so the view can be linked and reloaded. */
export function useOpenTicket(): (id: string) => void {
  const [params, setParams] = useSearchParams();
  return (id: string) => {
    const next = new URLSearchParams(params);
    next.set("ticket", id);
    setParams(next);
  };
}
