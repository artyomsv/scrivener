import {
  Button,
  Dialog,
  DialogTrigger,
  Heading,
  Label,
  ListBox,
  ListBoxItem,
  Modal,
  ModalOverlay,
  Popover,
  Select,
  SelectValue,
} from 'react-aria-components';
import type { SectionProps } from './section';

export default function AriaSection({ t }: SectionProps) {
  return (
    <section>
      <DialogTrigger>
        <Button data-testid="dialog-open">{t('dialog.open')}</Button>
        <ModalOverlay className="overlay" isDismissable>
          <Modal className="modal">
            <Dialog data-testid="dialog">
              <Heading slot="title">{t('dialog.title')}</Heading>
              <Button slot="close" data-testid="dialog-close">
                {t('dialog.close')}
              </Button>
            </Dialog>
          </Modal>
        </ModalOverlay>
      </DialogTrigger>
      <Select placeholder={t('select.placeholder')}>
        <Label>{t('select.label')}</Label>
        <Button data-testid="select-open">
          <SelectValue data-testid="select-value" />
        </Button>
        <Popover className="popover">
          <ListBox>
            <ListBoxItem id="first" data-testid="select-first">
              {t('select.first')}
            </ListBoxItem>
            <ListBoxItem id="second" data-testid="select-second">
              {t('select.second')}
            </ListBoxItem>
          </ListBox>
        </Popover>
      </Select>
    </section>
  );
}
